# 💰 Kyo Economy

![Minecraft Version](https://img.shields.io/badge/Minecraft-26.4-2ea44f?style=for-the-badge&logo=minecraft)
![Platform](https://img.shields.io/badge/Fabric-Server--Side-E3C95A?style=for-the-badge)
![API](https://img.shields.io/badge/SGUI%20%26%20Placeholder%20API-v3-blue?style=for-the-badge)

**Kyo Economy** là mod kinh tế và giao thương **100% Server-Side** trên Fabric (Minecraft **26.4**), thiết kế cho **TEA Server**. Người chơi không cần cài thêm mod hay tải resource pack riêng ở Client nhưng vẫn sử dụng đầy đủ Cửa Hàng Máy Chủ đa tầng, Chợ Đen có bản nháp chống mua hụt, Thẩm Định Phù Phép, Bảng Xếp Hạng Phú Hộ và hiển thị đa ngôn ngữ tự động theo ngôn ngữ game của từng người.

---

## ✨ Tính Năng Nổi Bật

* 🛡️ **Lưu Trữ An Toàn & Chống Gian Lận:** Sử dụng `DataFixerUpper (DFU)` / `RecordCodecBuilder` lưu số dư bằng số nguyên `long` theo đơn vị **Hào** (`1 Xu = 1,000 Hào`). Kiểm tra số tiền bằng `BigDecimal` chặn `NaN`/`Infinity`/tràn số, ghi `commands.json`, `shop.json` & `market_state.json` kiểu dirty-flush + `.tmp` atomic move, và ghi **Audit Log** bất đồng bộ theo ngày (`config/kyoeconomy/logs/`) cho API, lệnh quản trị, `/pay`, `/shop`, `/ah` và đồ Hòm Thư hết hạn.
* 🌍 **Đa Ngôn Ngữ Server-Side (`KyoLang`):** Tự động phục vụ ngôn ngữ theo `clientInformation().language()` (`en_us.json`, `vi_vn.json`, hỗ trợ thả thêm file `<locale>.json` mà không cần sửa code). Khi mod cập nhật, các chuỗi mặc định cũ tự nâng cấp qua `OUTDATED_DEFAULTS` và dọn key thừa nhưng vẫn giữ nguyên dòng Admin đã chỉnh tay.
* 🔀 **Hệ Thống Lệnh Đa Alias (`commands.json`):** Gán nhiều tên gọi song song cho mỗi lệnh (ví dụ `/bal`, `/sodu`, `/shop`, `/cuahang`, `/ah`, `/choden`).
* 🛍️ **Admin Shop Đa Tầng (`/shop`):** 6 danh mục (`blocks`, `food`, `materials`, `equipment`, `mob_drops`, `special`), mua 1 / mua stack, bán 1 / bán hết, kéo thả bán nhanh, khóa giá mua lúc mở trang, không làm rớt đồ ra đất khi túi đầy, thẩm định giá phù phép (xét độ bền từ 20% trở lên, loại bỏ lời nguyền) và **tự chặn thu mua đồ custom/đổi tên/có Lore/hộp hoặc túi đang chứa đồ**.
* 📈 **Thị Trường Biến Động Hàng Ngày:** Các mặt hàng động tự cập nhật cung–cầu, chốt phiên sóng giá mỗi **22:00** (giờ hệ thống) kèm tin đồn thị trường trên chat.
* 🏪 **Chợ Đen Người Chơi (`/ah [mail]`):** Chia 3 khu (**Khu Mua Sắm**, **Gian Hàng Của Tôi**, **Hòm Thư Hoàn Trả**), tối đa **15 món/người**, hạn ký gửi **7 ngày** + lưu Hòm Thư **7 ngày**, thuế sàn **5%** (tính chống tràn), kiểm tra trần ví người bán, tổng kết doanh thu bán offline khi đăng nhập. Hỗ trợ quy trình **Bản Nháp → Chỉnh Giá → Xác Nhận** (giữ nguyên đồ trong túi cho đến khi xác nhận), khóa giá lúc render và giữ đồ nguyên trong Hòm Thư nếu túi đầy.
* 🛠️ **Bảng Quản Trị Shop Trực Quan (`/eco config`):** Kéo thả thêm/cập nhật đồ vào `shop.json` (khóa an toàn vùng thả `0..44`), 4 chế độ (Chỉnh giá/Min, Chỉnh Max/Dao động, Đổi danh mục, Xóa nhanh), 7 bước nhảy (`0.01` → `10,000` Xu), tự định giá tham chiếu theo công thức/nhóm vật liệu, Sắp xếp thông minh, Quay giá ngay và Hot-Reload.
* 🏆 **Bảng Xếp Hạng & Danh Hiệu Top 5:** Quét định kỳ mỗi 5 phút (và khi người chơi đăng nhập), gán Vanilla Scoreboard Teams `kyo_rank_1..5` kèm màu sắc và danh hiệu theo ngôn ngữ người giữ hạng (giới hạn mặc định của gói team Vanilla).

---

## 📦 Yêu Cầu Cài Đặt (Dependencies)

* **Minecraft:** `26.4` (Fabric)
* **Fabric API** (tương thích 26.4)
* **SGUI** (Server-side GUIs)
* **Placeholder API** (`eu.pb4:placeholder-api` v3+)

---

## 💻 Danh Sách Lệnh & Quyền Hạn

| Lệnh mặc định | Chức năng | Quyền hạn |
| :--- | :--- | :--- |
| `/bal [người chơi]` | Xem số dư của bản thân hoặc người chơi khác. | Mọi người chơi |
| `/pay <người chơi> <số xu>` | Chuyển tiền cho người chơi khác (tối thiểu `0.001` Xu). | Mọi người chơi |
| `/shop` | Mở Cửa Hàng Máy Chủ (6 danh mục). | Mọi người chơi |
| `/ah` | Mở Sảnh Chợ Đen (Khu Mua Sắm, Gian Hàng, Hòm Thư). | Mọi người chơi |
| `/ah mail` | Mở thẳng Hòm Thư Hoàn Trả Chợ Đen. | Mọi người chơi |
| `/eco config` | Mở giao diện Quản Trị Shop (9x6). | **Admin (Gamemaster / OP)** |
| `/eco add <mục tiêu> <số xu>` | Cộng tiền cho người chơi (tối thiểu `0.001` Xu). | **Admin (Gamemaster / OP)** |
| `/eco remove <mục tiêu> <số xu>` | Trừ tiền người chơi (chỉ trừ khi đủ số dư). | **Admin (Gamemaster / OP)** |
| `/eco set <mục tiêu> <số xu>` | Đặt số dư người chơi (tối thiểu `0` Xu). | **Admin (Gamemaster / OP)** |
| `/eco reload` | Tải lại config, `shop.json`, `market_state.json`, lang và đồng bộ lệnh/leaderboard. | **Admin (Gamemaster / OP)** |
| `/eco help` | Xem tóm tắt toàn bộ lệnh (hiển thị đúng alias đang bật). | **Admin (Gamemaster / OP)** |

*(Tên các lệnh gốc có thể mở rộng bằng chuỗi đơn hoặc mảng chuỗi trong `config/kyoeconomy/commands.json`.)*

---

## 🧰 Cấu Hình (`config/kyoeconomy/`)

### 1. `commands.json` (Alias Đa Ngôn Ngữ)
Mỗi khóa nhận một chuỗi đơn (ví dụ `"bal"`) hoặc một mảng chuỗi:
```json
{
  "command_balance": ["bal", "money", "sodu", "tien"],
  "command_pay": ["pay", "transfer", "chuyentien", "ck"],
  "command_shop": ["shop", "store", "cuahang", "chinhhang"],
  "command_ah": ["ah", "market", "choden", "chotroi"],
  "command_admin": ["eco", "economy", "quantritien"]
}
```

### 2. `shop.json` (Danh Mục & Giá Cố Định / Dao Động)
```json
{
  "items": [
    {
      "item_id": "minecraft:cobblestone",
      "name": "Đá Cuội Xây Dựng",
      "min_price": 5.0,
      "max_price": 10.0,
      "category": "blocks"
    },
    {
      "item_id": "minecraft:diamond_sword",
      "name": "Kiếm Kim Cương",
      "price": 500.0,
      "category": "equipment"
    }
  ]
}
```
* **6 giá trị `category` hợp lệ:** `blocks`, `food`, `materials`, `equipment`, `mob_drops`, `special` (mọi giá trị khác tự đưa về `special`).
* **Tỷ lệ thu mua cơ bản:** `10%` giá niêm yết (hoặc `min_price` với hàng dao động) cộng thưởng phù phép khi độ bền còn từ `20%` trở lên.
* **`market_state.json`:** Tự động lưu điểm cung–cầu, sóng giá và ngày chốt phiên `22:00` (xả đĩa định kỳ mỗi 30 giây nếu có thay đổi và khi tắt server). Lưu ý: `/eco reload` nạp lại trực tiếp từ ổ đĩa để giữ thao tác sửa tay trên file này.

### 3. `lang/` & `logs/`
* **`lang/en_us.json`, `lang/vi_vn.json`:** Toàn bộ nội dung giao diện và thông báo. Có thể thêm file `<mã_ngôn_ngữ>.json` (UTF-8) rồi chạy `/eco reload`.
* **`logs/audit-YYYY-MM-DD.log`:** Nhật ký kiểm toán các giao dịch API, `/pay`, `/eco`, `/shop`, `/ah`, biến động giá và đồ Hòm Thư hết hạn; tự dọn file cũ hơn **30 ngày**.

---

## 🎮 Hướng Dẫn Tương Tác Nhanh

### Cửa Hàng Máy Chủ (`/shop`)
* **Trên ô Shop (khung trên):** Chuột Trái mua 1 | `Shift + Chuột Trái` mua cả stack | Chuột Phải bán 1 | `Shift + Chuột Phải` bán hết.
* **Kéo & Thả bán:** Cầm đồ từ túi bấm vào vùng `0..44` của tab cửa hàng để thanh lý ngay (tự chặn đồ đổi tên, có Lore, đồ custom hoặc hộp/túi chứa đồ).
* **Trong Túi Đồ (khung dưới):** Chuột Trái tự do sắp xếp | Chuột Phải thẩm định giá chi tiết (vẫn xem được cảnh báo với đồ custom/chứa đồ) | `Shift + Chuột Phải` bán đứt ô đó.

### Chợ Đen (`/ah`)
* **Khu Mua Sắm:** Lọc danh mục, sắp xếp giá/thời gian; giá được khóa tại thời điểm mở trang để tránh mua hớ nếu người bán đổi giá bất ngờ.
* **Gian Hàng Của Tôi:** Kéo thả vào khung trên (hoặc `Shift + Click` trong túi) để đưa vào **Bản Nháp** (slot `48` — đồ vẫn giữ an toàn trong túi), chỉnh giá (`±` bước nhảy, `Shift` x10) rồi bấm **Xác Nhận** (slot `50`) mới đăng bán công khai và phát thông báo.
* **Hòm Thư Hoàn Trả (`/ah mail`):** Nếu túi đồ không đủ chỗ, vật phẩm vẫn nằm nguyên trong Hòm Thư thay vì rớt ra đất.

---

## 🔗 Placeholder API (Cho Scoreboard, TabList & Chat)

Hoạt động thông qua `eu.pb4:placeholder-api` v3+, không cần liên kết code trực tiếp giữa các mod:

| Placeholder | Kết quả trả về |
| :--- | :--- |
| `%kyoeconomy:balance%` | Số dư rút gọn thông minh (`15.5k Xu`, `1.2M Xu`, `4B Xu`, `1T Xu`; giữ nguyên Xu/Hào nếu dưới `1,000` Xu). |
| `%kyoeconomy:rank%` | Thứ hạng số dư hiện tại (`1`, `2`, `3`... cho người chơi có số dư `> 0`; trả về `-` nếu chưa xếp hạng). |
| `%kyoeconomy:title%` | Danh hiệu màu Top 1–5 theo ngôn ngữ Client của người chơi (trả về rỗng nếu ngoài Top 5). |

---

## 🧩 Tích Hợp Tùy Chọn (Optional Ecosystem Integration)

Kyo Economy **chạy hoàn toàn độc lập** và không phụ thuộc bắt buộc vào bất kỳ mod Kyo nào khác. Các tích hợp dưới đây đều là tùy chọn:

* **Kyo Scoreboard (hoặc mod HUD/TabList hỗ trợ Placeholder API v3):** Chỉ cần chèn `%kyoeconomy:balance%`, `%kyoeconomy:rank%` hoặc `%kyoeconomy:title%` vào cấu hình Scoreboard/TabList — không cần sửa code Java hay khai báo dependency.
* **Kyo Fishing / Kyo Event PvE / Addon khác (`KyoEconomyAPI`):** Khai báo `kyoeconomy` dạng `modCompileOnly` / `modImplementation` (qua Maven), không đóng gói lồng vào `.jar` con. Các hàm chính trong `kyoeconomy.api.KyoEconomyAPI`:
  * `getBalanceInHao / getBalanceInXu`
  * `addMoneyInHao / addMoneyInXu`
  * `removeMoneyInHao / removeMoneyInXu`
  * `hasEnoughInHao / hasEnoughInXu`
  * `setBalanceInHao / setBalanceInXu`
  * `transferInHao / transferInXu`
  * `xuToHao / haoToXu`
  * `formatMoney / formatMoneyComponent / formatCompactMoney`
* **Kyo Anti-Alt (tùy chọn bên ngoài):** Kyo Economy không tích hợp cứng vào hệ thống chống clone; nếu cần giới hạn giao dịch tài khoản phụ, đặt lớp kiểm tra ở phía mod anti-alt hoặc addon cầu nối riêng để giữ lõi kinh tế gọn nhẹ.

---

# Phát triển bởi Kyo - Dành riêng cho hệ sinh thái TEA Server.