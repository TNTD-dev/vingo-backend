#!/usr/bin/env python3
"""Nạp 5 sự kiện mẫu (3 bóng đá, 2 concert) ở SVĐ Quốc gia Mỹ Đình qua API admin thật.

Đi đúng luồng của admin UI: nhập sân (overview + layout FOOTBALL, rồi layout CONCERT),
tạo sự kiện, hạng vé, gán hạng cho từng khu, tạo suất, công bố. Dữ liệu vì vậy đã qua
validator SVG và các ràng buộc nghiệp vụ như khi admin tự làm.

Cần: Postgres/Redis local đang chạy, API chạy profile api,local ở http://localhost:8080.

    python3 scripts/seed_demo_events.py \\
        --overview ~/Downloads/OVERVIEW_ROOT_FIXED.svg \\
        --football ~/Downloads/FOOTBALL_LAYOUT_FIXED.svg \\
        --concert  ~/Downloads/CONCERT_LAYOUT_FIXED.svg

Chạy lại sẽ thêm phiên bản sơ đồ và 5 sự kiện mới vào cùng sân (không xoá gì). Chỉ dùng trên máy local.
Tài khoản admin@vingo.local / buyer@vingo.local được tạo nếu chưa có (mật khẩu Vingo@2026).
"""

from __future__ import annotations

import argparse
import json
import re
import subprocess
import tempfile
import sys
import urllib.error
import urllib.request
import uuid
from datetime import datetime, timedelta, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
COMPOSE = ["docker", "compose", "-f", str(ROOT / "deploy/compose.dev.yaml")]
VN = timezone(timedelta(hours=7))

# Cùng hash Argon2 của scripts/seed.sql (mật khẩu Vingo@2026).
PASSWORD_HASH = "$argon2id$v=19$m=16384,t=2,p=1$RcFCYFjO41/Yy1aVhfrhFA$DxphoNYrGaJkZEoh8AXZB6TmW/8MPSGalW7lpf0bNMw"

USERS_SQL = f"""
INSERT INTO user_account (email, phone, full_name, password_hash, role, email_verified_at) VALUES
    ('admin@vingo.local', '+84900000001', 'Admin Vingo',    '{PASSWORD_HASH}', 'ADMIN', now()),
    ('buyer@vingo.local', '+84900000002', 'Nguyễn Văn Mua', '{PASSWORD_HASH}', 'BUYER', now())
ON CONFLICT (email) DO NOTHING;
"""

VENUE = {
    "name": "Sân vận động Quốc gia Mỹ Đình",
    "address": "Đường Lê Đức Thọ, phường Mỹ Đình 1",
    "district": "Nam Từ Liêm",
    "city": "HN",
    "lat": 21.020500,
    "lng": 105.763800,
    "rules": (
        "Mở cửa trước giờ diễn 120 phút. Vào đúng cổng in trên vé, mỗi vé một lượt vào. "
        "Không mang pháo sáng, chất cháy nổ, vũ khí, chai thuỷ tinh, đồ uống có cồn và gậy selfie. "
        "Trẻ em dưới 1m2 đi cùng người lớn và vẫn cần vé. Vé đã mua không đổi, không hoàn tiền."
    ),
}

# Ảnh Wikimedia Commons, giấy phép CC (ghi ở từng dòng). (mobile, desktop).
WIKI = "https://upload.wikimedia.org/wikipedia/commons"
POSTERS = {
    # Đội tuyển Việt Nam ra sân ở Mỹ Đình, AFF Cup 2008 (CC BY-SA 2.0) / ăn mừng vô địch ASEAN 2024 (CC BY-SA 3.0).
    "national": (
        f"{WIKI}/thumb/a/a3/Vietnam_football_team_My_Dinh_AFF_Cup_2008.jpg/960px-Vietnam_football_team_My_Dinh_AFF_Cup_2008.jpg",
        f"{WIKI}/7/7f/Vietnam_celebrating_2024_ASEAN_Championship_title.png",
    ),
    # SVĐ Mỹ Đình về đêm (CC BY-SA 3.0).
    "vleague": (
        f"{WIKI}/thumb/7/73/SV%C4%90_M%E1%BB%B9_%C4%90%C3%ACnh.JPG/960px-SV%C4%90_M%E1%BB%B9_%C4%90%C3%ACnh.JPG",
        f"{WIKI}/thumb/7/73/SV%C4%90_M%E1%BB%B9_%C4%90%C3%ACnh.JPG/1280px-SV%C4%90_M%E1%BB%B9_%C4%90%C3%ACnh.JPG",
    ),
    # SVĐ Thiên Trường, sân nhà Thép Xanh Nam Định (CC BY-SA 4.0).
    "cup": (
        f"{WIKI}/thumb/b/b3/S%C3%A2n_v%E1%BA%ADn_%C4%91%E1%BB%99ng_Thi%C3%AAn_Tr%C6%B0%E1%BB%9Dng.jpg/960px-S%C3%A2n_v%E1%BA%ADn_%C4%91%E1%BB%99ng_Thi%C3%AAn_Tr%C6%B0%E1%BB%9Dng.jpg",
        f"{WIKI}/thumb/b/b3/S%C3%A2n_v%E1%BA%ADn_%C4%91%E1%BB%99ng_Thi%C3%AAn_Tr%C6%B0%E1%BB%9Dng.jpg/1280px-S%C3%A2n_v%E1%BA%ADn_%C4%91%E1%BB%99ng_Thi%C3%AAn_Tr%C6%B0%E1%BB%9Dng.jpg",
    ),
    # Khán giả giơ điện thoại quay pháo hoa (CC BY-SA 4.0).
    "countdown": tuple(
        f"{WIKI}/thumb/8/8d/DSC_6224_Front-row_perspective_silhouetted_crowd_lifts_phones_to_capture_bright_pink_fireworks_bursting_in_the_night_sky.jpg/{w}px-DSC_6224_Front-row_perspective_silhouetted_crowd_lifts_phones_to_capture_bright_pink_fireworks_bursting_in_the_night_sky.jpg"
        for w in (960, 1280)
    ),
    # Sân khấu concert ngoài trời, đám đông lớn (CC BY 2.0).
    "festival": tuple(
        f"{WIKI}/thumb/1/1a/A_large_crowd_enjoys_a_music_concert_illuminated_by_colorful_lights_and_a_stunning_stage_display.jpg/{w}px-A_large_crowd_enjoys_a_music_concert_illuminated_by_colorful_lights_and_a_stunning_stage_display.jpg"
        for w in (960, 1280)
    ),
}


def football_tier(code: str) -> str:
    """Hạng vé theo mã khu của sơ đồ bóng đá: A = khán đài chính, B = đối diện, C/D = hai đầu sân."""
    if "PRESS" in code:
        return "PRESS"
    if "VIP" in code:
        return "VIP"
    stand, level = code.split("-")[0], code.split("-")[1]
    if stand == "A":
        return "A2" if level == "T2" else "A5"
    if stand == "B":
        return "B2" if level == "T2" else "B5"
    return "CD"


def concert_tier(code: str) -> str:
    """Hạng vé theo tiền tố mã khu của sơ đồ concert (VIP, PLATINUM, CAT1…CAT5)."""
    return code.split("-")[0]


FOOTBALL_TIERS = {
    # key: (tên hạng, màu)
    "VIP": ("VIP khán đài A", "#B8860B"),
    "A2": ("Khán đài A tầng 2", "#E4572E"),
    "B2": ("Khán đài B tầng 2", "#F3A712"),
    "A5": ("Khán đài A tầng 5", "#2E86AB"),
    "B5": ("Khán đài B tầng 5", "#4C956C"),
    "CD": ("Khán đài C/D (sau cầu môn)", "#7F8C8D"),
    "PRESS": ("Khu báo chí (không bán)", "#34495E"),
}

CONCERT_TIERS = {
    "VIP": ("VIP đứng sát sân khấu", "#8E44AD"),
    "PLATINUM": ("Platinum", "#5D6D7E"),
    "CAT1": ("CAT 1", "#C0392B"),
    "CAT2": ("CAT 2", "#D35400"),
    "CAT3": ("CAT 3", "#F1C40F"),
    "CAT4": ("CAT 4", "#16A085"),
    "CAT5": ("CAT 5 (tầm nhìn hạn chế)", "#7F8C8D"),
}


def at(day: str, hm: str) -> datetime:
    """Giờ Việt Nam -> datetime UTC."""
    return datetime.fromisoformat(f"{day}T{hm}:00").replace(tzinfo=VN).astimezone(timezone.utc)


def iso(dt: datetime) -> str:
    return dt.astimezone(timezone.utc).isoformat().replace("+00:00", "Z")


def events(now: datetime) -> list[dict]:
    open_ = now - timedelta(days=3)  # đã mở bán
    return [
        {
            "layout": "FOOTBALL",
            "body": {
                "title": "Việt Nam vs Thái Lan – Chung kết lượt về ASEAN Cup 2026",
                "description": (
                    "Trận chung kết lượt về giải vô địch bóng đá Đông Nam Á 2026 trên sân Mỹ Đình. "
                    "Đội tuyển Việt Nam tiếp đón Thái Lan trong cuộc tái đấu kình địch khu vực.\n\n"
                    "Mở cửa từ 17:30, khai mạc 19:30. Khán giả vào theo cổng in trên vé; "
                    "khán đài A tầng 2 có khu VIP và khu báo chí (không bán). Mỗi đơn tối đa 4 vé."
                ),
                "category": "FOOTBALL",
                "home_team": "Việt Nam",
                "away_team": "Thái Lan",
                "league": "ASEAN Mitsubishi Electric Cup 2026",
                "round": "Chung kết lượt về",
                "poster_mobile_url": POSTERS["national"][0],
                "poster_desktop_url": POSTERS["national"][1],
                "max_tickets_per_order": 4,
            },
            "prices": {"VIP": 2_500_000, "A2": 1_200_000, "B2": 900_000, "A5": 600_000, "B5": 500_000, "CD": 300_000},
            "showtimes": [
                {"start": at("2027-01-17", "19:30"), "hours": 2, "opens": open_},
            ],
        },
        {
            "layout": "FOOTBALL",
            "body": {
                "title": "Hà Nội FC vs Công an Hà Nội – Derby Thủ đô",
                "description": (
                    "Vòng 11 V.League 1 – 2026/27. Trận derby thủ đô được chuyển về Mỹ Đình để phục vụ "
                    "lượng khán giả lớn. Khu C dành cho cổ động viên đội khách, khu D cho cổ động viên đội nhà.\n\n"
                    "Mở cửa từ 17:15, bóng lăn 19:15."
                ),
                "category": "FOOTBALL",
                "home_team": "Hà Nội FC",
                "away_team": "Công an Hà Nội",
                "league": "V.League 1 – 2026/27",
                "round": "Vòng 11",
                "poster_mobile_url": POSTERS["vleague"][0],
                "poster_desktop_url": POSTERS["vleague"][1],
                "max_tickets_per_order": 6,
            },
            "prices": {"VIP": 800_000, "A2": 300_000, "B2": 250_000, "A5": 150_000, "B5": 120_000, "CD": 80_000},
            "showtimes": [
                {"start": at("2026-12-20", "19:15"), "hours": 2, "opens": open_},
            ],
        },
        {
            "layout": "FOOTBALL",
            "body": {
                "title": "Thép Xanh Nam Định vs Bangkok United – AFC Champions League Two",
                "description": (
                    "Vòng 1/8 lượt đi AFC Champions League Two 2026/27. Nhà vô địch V.League thi đấu "
                    "sân nhà tại Mỹ Đình theo yêu cầu cơ sở vật chất của AFC.\n\n"
                    "Vé mở bán từ 10:00 ngày 15/12/2026. Mở cửa từ 16:00, bóng lăn 18:00."
                ),
                "category": "FOOTBALL",
                "home_team": "Thép Xanh Nam Định",
                "away_team": "Bangkok United",
                "league": "AFC Champions League Two 2026/27",
                "round": "Vòng 1/8 – lượt đi",
                "poster_mobile_url": POSTERS["cup"][0],
                "poster_desktop_url": POSTERS["cup"][1],
                "max_tickets_per_order": 6,
            },
            "prices": {"VIP": 1_000_000, "A2": 400_000, "B2": 350_000, "A5": 200_000, "B5": 150_000, "CD": 100_000},
            "showtimes": [
                # Chưa mở bán: mở 10:00 15/12/2026 giờ VN.
                {"start": at("2027-02-11", "18:00"), "hours": 2, "opens": at("2026-12-15", "10:00")},
            ],
        },
        {
            "layout": "CONCERT",
            "body": {
                "title": "Countdown Party 2027 – Chào năm mới Mỹ Đình",
                "description": (
                    "Đại nhạc hội đếm ngược đón năm mới 2027 với hơn 15 nghệ sĩ V-pop, rap và EDM, "
                    "màn pháo hoa tầm thấp lúc 0:00 và sân khấu 360° đặt ở đầu sân phía C.\n\n"
                    "Mở cửa 19:00, chương trình 20:30 – 00:30. Khu VIP và Platinum là khu đứng trên mặt sân; "
                    "CAT 1–CAT 5 là ghế ngồi khán đài. Khán giả dưới 14 tuổi cần người lớn đi kèm. "
                    "Mỗi đơn tối đa 4 vé."
                ),
                "category": "CONCERT",
                "poster_mobile_url": POSTERS["countdown"][0],
                "poster_desktop_url": POSTERS["countdown"][1],
                "max_tickets_per_order": 4,
            },
            "prices": {
                "VIP": 4_500_000, "PLATINUM": 3_200_000, "CAT1": 2_500_000, "CAT2": 1_800_000,
                "CAT3": 1_200_000, "CAT4": 800_000, "CAT5": 500_000,
            },
            "showtimes": [
                {"start": at("2026-12-31", "20:30"), "hours": 4, "opens": now - timedelta(days=14)},
            ],
        },
        {
            "layout": "CONCERT",
            "body": {
                "title": "Hanoi Sound Festival 2027",
                "description": (
                    "Lễ hội âm nhạc hai đêm ngoài trời: đêm 1 indie & rock, đêm 2 pop & EDM, "
                    "mỗi đêm 8 tiết mục trong và ngoài nước. Vé bán riêng theo từng đêm.\n\n"
                    "Mở cửa 16:00, chương trình 18:00 – 23:00. Có khu ẩm thực và gửi xe tại cổng phía Lê Đức Thọ. "
                    "Mỗi đơn tối đa 6 vé."
                ),
                "category": "CONCERT",
                "poster_mobile_url": POSTERS["festival"][0],
                "poster_desktop_url": POSTERS["festival"][1],
                "max_tickets_per_order": 6,
            },
            "prices": {
                "VIP": 3_000_000, "PLATINUM": 2_200_000, "CAT1": 1_800_000, "CAT2": 1_300_000,
                "CAT3": 900_000, "CAT4": 600_000, "CAT5": 400_000,
            },
            "showtimes": [
                {"start": at("2027-03-20", "18:00"), "hours": 5, "opens": open_},
                {"start": at("2027-03-21", "18:00"), "hours": 5, "opens": open_},
            ],
        },
    ]


class Api:
    def __init__(self, base: str, token: str):
        self.base = base.rstrip("/")
        self.token = token

    def call(self, method: str, path: str, body=None, raw: bytes | None = None, content_type: str | None = None):
        headers = {"Authorization": f"Bearer {self.token}", "Accept": "application/json, application/problem+json"}
        data = raw
        if body is not None:
            data = json.dumps(body).encode()
            headers["Content-Type"] = "application/json"
        elif content_type:
            headers["Content-Type"] = content_type
        req = urllib.request.Request(self.base + path, data=data, method=method, headers=headers)
        try:
            with urllib.request.urlopen(req, timeout=600) as resp:
                text = resp.read().decode()
                return json.loads(text) if text else None
        except urllib.error.HTTPError as e:
            sys.exit(f"{method} {path} -> {e.code}\n{e.read().decode()[:4000]}")

    def upload(self, path: str, revision: int, files: list[Path]):
        boundary = uuid.uuid4().hex
        parts = [f'--{boundary}\r\nContent-Disposition: form-data; name="revision"\r\n\r\n{revision}\r\n'.encode()]
        for f in files:
            parts.append(
                f'--{boundary}\r\nContent-Disposition: form-data; name="files"; filename="{f.name}"\r\n'
                f"Content-Type: image/svg+xml\r\n\r\n".encode() + f.read_bytes() + b"\r\n")
        parts.append(f"--{boundary}--\r\n".encode())
        return self.call("POST", path, raw=b"".join(parts), content_type=f"multipart/form-data; boundary={boundary}")


def psql(sql: str) -> None:
    subprocess.run([*COMPOSE, "exec", "-T", "postgres", "psql", "-Xq", "-U", "vingo", "-d", "vingo",
                    "-v", "ON_ERROR_STOP=1"], input=sql.encode(), check=True)


def psql_rows(sql: str) -> list[str]:
    out = subprocess.run([*COMPOSE, "exec", "-T", "postgres", "psql", "-XqAt", "-U", "vingo", "-d", "vingo",
                          "-c", sql], check=True, capture_output=True, text=True).stdout
    return [line for line in out.splitlines() if line]


def with_field_area(overview: Path) -> Path:
    """Khu đứng của concert nằm trên mặt sân, mà mọi zone phải nằm trong một AREA của nền.
    Nếu nền chưa có AREA cho mặt sân, thêm AREA__FIELD trùng hình PITCH (cùng màu, không đổi hình vẽ)."""
    svg = overview.read_text()
    if 'id="AREA__FIELD"' in svg:
        return overview
    m = re.search(r'<path id="PITCH" d="([^"]+)"[^>]*/>', svg)
    if not m:
        sys.exit("Nền không có path PITCH để dựng AREA__FIELD.")
    fill = re.search(r'fill="([^"]+)"', m.group(0))
    area = f'<path id="AREA__FIELD" d="{m.group(1)}" fill="{fill.group(1) if fill else "#DCE8D6"}"/>'
    out = Path(tempfile.mkdtemp()) / overview.name
    out.write_text(svg[:m.end()] + area + svg[m.end():])
    print(f"  Nền chưa có AREA mặt sân, đã thêm AREA__FIELD vào bản sao {out}")
    return out


def import_layout(api: Api, layout_type: str, name: str, overview: Path, detail: Path,
                  venue_id: str | None = None, overview_id: str | None = None) -> dict:
    create = {k: v for k, v in {"target_venue_id": venue_id, "overview_id": overview_id}.items() if v}
    s = api.call("POST", "/admin/venue-imports", create)
    sid = s["id"]
    draft = {"layout_name": name, "layout_type": layout_type}
    if not venue_id:
        draft |= {"venue": VENUE, "overview_name": "Tổng quan Mỹ Đình"}
    s = api.call("PATCH", f"/admin/venue-imports/{sid}", {"revision": s["revision"], "draft_data": draft})
    files = [detail] if overview_id else [overview, detail]
    s = api.upload(f"/admin/venue-imports/{sid}/files", s["revision"], files)
    preview = api.call("POST", f"/admin/venue-imports/{sid}/preview", {"revision": s["revision"]})
    if not preview.get("valid", True):
        sys.exit(f"Preview {layout_type} không hợp lệ:\n{json.dumps(preview.get('issues'), ensure_ascii=False, indent=1)[:4000]}")
    result = api.call("POST", f"/admin/venue-imports/{sid}/complete", {"revision": s["revision"]})
    print(f"  {layout_type}: layout {result['layout_id']}")
    return result


def create_event(api: Api, spec: dict, layout_id: str) -> str:
    ev = api.call("POST", "/admin/events", {**spec["body"], "seat_layout_id": layout_id})
    eid = ev["id"]
    tiers_def = FOOTBALL_TIERS if spec["layout"] == "FOOTBALL" else CONCERT_TIERS
    tier_of = football_tier if spec["layout"] == "FOOTBALL" else concert_tier

    tiers = [{"name": tiers_def[k][0], "color": tiers_def[k][1], "price": p} for k, p in spec["prices"].items()]
    if spec["layout"] == "FOOTBALL":
        # Mọi khu phải có hạng mới công bố được; khu báo chí gán hạng riêng rồi khoá ghế ở từng suất.
        tiers.append({"name": tiers_def["PRESS"][0], "color": tiers_def["PRESS"][1], "price": spec["prices"]["A2"]})
    api.call("PUT", f"/admin/events/{eid}/price-tiers", tiers)
    saved = api.call("GET", f"/admin/events/{eid}")["price_tiers"]
    by_name = {t["name"]: t.get("ticket_type_id") or t["id"] for t in saved}

    layout = api.call("GET", f"/admin/seat-layouts/{layout_id}")
    zone_prices = [{"zone_id": z["id"], "ticket_type_id": by_name[tiers_def[tier_of(z["code"])][0]]}
                   for z in layout["zones"]]
    press_zones = [z["id"] for z in layout["zones"] if tier_of(z["code"]) == "PRESS"]
    api.call("PUT", f"/admin/events/{eid}/zone-prices", zone_prices)

    for st in spec["showtimes"]:
        start = st["start"]
        created = api.call("POST", f"/admin/events/{eid}/showtimes", {
            "seat_layout_id": layout_id,
            "starts_at": iso(start),
            "ends_at": iso(start + timedelta(hours=st["hours"])),
            "sale_opens_at": iso(st["opens"]),
            "sale_closes_at": iso(start - timedelta(hours=1)),
        })
        if press_zones:
            seat_ids = psql_rows(
                "SELECT id FROM seat WHERE zone_id IN ("
                + ",".join(f"'{z}'" for z in press_zones) + ") ORDER BY id")
            for i in range(0, len(seat_ids), 200):
                api.call("POST", f"/admin/showtimes/{created['id']}/seats/block",
                         {"seat_ids": seat_ids[i:i + 200], "reason": "Khu báo chí, không bán vé"})
    api.call("POST", f"/admin/events/{eid}/publish")
    print(f"  {spec['body']['title']}: {eid} ({len(zone_prices)} khu, {len(spec['showtimes'])} suất)")
    return eid


def main() -> None:
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--overview", type=Path, required=True)
    p.add_argument("--football", type=Path, required=True)
    p.add_argument("--concert", type=Path, required=True)
    p.add_argument("--api", default="http://localhost:8080/api/v1")
    a = p.parse_args()

    print("Tạo tài khoản admin/buyer nếu chưa có…")
    psql(USERS_SQL)
    token = subprocess.run([str(ROOT / "scripts/dev-token.sh"), "admin"], check=True,
                           capture_output=True, text=True).stdout.strip()
    api = Api(a.api, token)

    print("Nhập sân Mỹ Đình…")
    overview = with_field_area(a.overview)
    # Chạy lại: thêm phiên bản nền/layout mới vào sân đã có thay vì tạo sân trùng tên.
    existing = psql_rows("SELECT id FROM venue WHERE deleted_at IS NULL AND name = '"
                         + VENUE["name"].replace("'", "''") + "' ORDER BY created_at LIMIT 1")
    fb = import_layout(api, "FOOTBALL", "Mỹ Đình – Bóng đá", overview, a.football,
                       venue_id=existing[0] if existing else None)
    ct = import_layout(api, "CONCERT", "Mỹ Đình – Concert sân khấu đầu C", overview, a.concert,
                       venue_id=fb["venue_id"], overview_id=fb["overview_id"])
    layouts = {"FOOTBALL": fb["layout_id"], "CONCERT": ct["layout_id"]}

    print("Tạo sự kiện…")
    now = datetime.now(timezone.utc)
    for spec in events(now):
        create_event(api, spec, layouts[spec["layout"]])

    subprocess.run([*COMPOSE, "exec", "-T", "redis", "redis-cli", "FLUSHDB"], check=True, capture_output=True)
    print("Xong. Đã xoá cache Redis.")


if __name__ == "__main__":
    main()
