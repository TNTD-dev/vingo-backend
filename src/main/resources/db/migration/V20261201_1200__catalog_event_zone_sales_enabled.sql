-- =============================================================================
-- V20261201_1200__catalog_event_zone_sales_enabled.sql
--
-- Bổ sung trạng thái mở bán theo khu cho từng sự kiện (event_zone.sales_enabled,
-- mặc định true) và cho phép ticket_type_id trống để lưu trạng thái tắt bán của
-- khu chưa gán hạng vé khi sự kiện còn DRAFT.
-- Cập nhật trigger đồng bộ SKU để bỏ qua dòng event_zone chưa có ticket_type_id
-- và giữ nguyên SKU khi đổi trạng thái bán.
-- =============================================================================

ALTER TABLE event_zone
    ADD COLUMN IF NOT EXISTS sales_enabled boolean NOT NULL DEFAULT true,
    ALTER COLUMN ticket_type_id DROP NOT NULL;

COMMENT ON COLUMN event_zone.sales_enabled IS 'Trạng thái mở bán của khu trong sự kiện; false = tắt bán, loại khỏi kênh mua công khai và chặn giữ chỗ';

CREATE INDEX IF NOT EXISTS event_zone_disabled_idx
    ON event_zone (event_id)
    WHERE sales_enabled = false;

CREATE OR REPLACE FUNCTION sync_event_zone_skus()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    v_zone_kind zone_kind;
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF OLD.ticket_type_id IS NOT NULL THEN
            SELECT z.kind INTO v_zone_kind FROM zone z WHERE z.id = OLD.zone_id;
            IF v_zone_kind = 'SEATED' THEN
                DELETE FROM sku s
                USING seat se
                WHERE s.event_id = OLD.event_id
                  AND s.ticket_type_id = OLD.ticket_type_id
                  AND s.seat_id = se.id
                  AND se.zone_id = OLD.zone_id
                  AND NOT EXISTS (SELECT 1 FROM order_seat os WHERE os.sku_id = s.id);
            ELSE
                DELETE FROM sku s
                WHERE s.event_id = OLD.event_id
                  AND s.ticket_type_id = OLD.ticket_type_id
                  AND s.zone_id = OLD.zone_id
                  AND NOT EXISTS (SELECT 1 FROM order_standing ost WHERE ost.sku_id = s.id);
            END IF;
        END IF;
        RETURN OLD;
    END IF;

    IF TG_OP = 'UPDATE'
       AND OLD.ticket_type_id IS NOT NULL
       AND OLD.ticket_type_id IS DISTINCT FROM NEW.ticket_type_id THEN
        SELECT z.kind INTO v_zone_kind FROM zone z WHERE z.id = OLD.zone_id;
        IF v_zone_kind = 'SEATED' THEN
            DELETE FROM sku s
            USING seat se
            WHERE s.event_id = OLD.event_id
              AND s.ticket_type_id = OLD.ticket_type_id
              AND s.seat_id = se.id
              AND se.zone_id = OLD.zone_id
              AND NOT EXISTS (SELECT 1 FROM order_seat os WHERE os.sku_id = s.id);
        ELSE
            DELETE FROM sku s
            WHERE s.event_id = OLD.event_id
              AND s.ticket_type_id = OLD.ticket_type_id
              AND s.zone_id = OLD.zone_id
              AND NOT EXISTS (SELECT 1 FROM order_standing ost WHERE ost.sku_id = s.id);
        END IF;
    END IF;

    IF NEW.ticket_type_id IS NULL THEN
        RETURN NEW;
    END IF;

    SELECT z.kind INTO v_zone_kind
    FROM zone z
    WHERE z.id = NEW.zone_id AND z.seat_map_id = NEW.seat_map_id;

    IF v_zone_kind = 'SEATED' THEN
        INSERT INTO sku (event_id, ticket_type_id, seat_map_id, seat_id, zone_id, zone_kind)
        SELECT NEW.event_id, NEW.ticket_type_id, NEW.seat_map_id, se.id, NULL, 'SEATED'::zone_kind
        FROM seat se
        WHERE se.zone_id = NEW.zone_id AND se.seat_map_id = NEW.seat_map_id
        ON CONFLICT (event_id, seat_id, ticket_type_id) WHERE seat_id IS NOT NULL DO NOTHING;
    ELSIF v_zone_kind = 'STANDING' THEN
        INSERT INTO sku (event_id, ticket_type_id, seat_map_id, seat_id, zone_id, zone_kind)
        VALUES (NEW.event_id, NEW.ticket_type_id, NEW.seat_map_id, NULL, NEW.zone_id, 'STANDING'::zone_kind)
        ON CONFLICT (event_id, zone_id, ticket_type_id) WHERE zone_id IS NOT NULL DO NOTHING;
    END IF;

    RETURN NEW;
END $$;

CREATE OR REPLACE FUNCTION sync_seat_to_event_skus()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    INSERT INTO sku (event_id, ticket_type_id, seat_map_id, seat_id, zone_id, zone_kind)
    SELECT ez.event_id, ez.ticket_type_id, ez.seat_map_id, NEW.id, NULL, 'SEATED'::zone_kind
    FROM event_zone ez
    WHERE ez.zone_id = NEW.zone_id
      AND ez.seat_map_id = NEW.seat_map_id
      AND ez.ticket_type_id IS NOT NULL
    ON CONFLICT (event_id, seat_id, ticket_type_id) WHERE seat_id IS NOT NULL DO NOTHING;
    RETURN NEW;
END $$;
