# atUI — UI & Canvas Manager (Paper 26.1 – 26.3 | Java 25)

Plugin Minecraft mã nguồn mở, nhẹ và không phụ thuộc NMS, cho phép tạo **HUD tùy chỉnh** và **Menu màn hình tương tác bằng con trỏ chuột** thông qua **BossBar + Resource Pack tự sinh**.

## Điểm nổi bật
- **Hỗ trợ trọn dải Paper `26.1`, `26.1.1`, `26.1.2`, `26.2`, `26.3` & Folia** trên **Java 25** (100% Paper/Adventure API, không cần NMS/reflection nên không vỡ khi nâng cấp bản nhỏ).
- **Không cần Core Shader dễ xung đột:** Định vị pixel chính xác bằng font `space` nhị phân + multi-ascent bitmap atlas và `ShadowColor.none()`, tương thích cả khi người chơi bật shaderpacks (Iris / Sodium / OptiFine).
- **Hỗ trợ đầy đủ Tiếng Việt UTF-8 — Tích hợp sẵn `Be Vietnam Pro` (Medium + Bold, SIL OFL):** Đóng gói sẵn font Tiếng Việt chuẩn quốc tế ngay trong JAR, tự động rasterize **3× supersampling** chống lem dấu tuyệt đối (không chạm dấu trên/dưới ở `Ắ`, `Ế`, `Ố`, `Ứ`, `Ệ`, `Ự`), hỗ trợ **True Bold** sắc nét và bổ sung đầy đủ ký hiệu `×`, `↻`, `⚖`, `◈` (vẫn cho phép tải thêm font từ `/atui font` hoặc đặt `.ttf`/`.otf` vào `plugins/atUI/fonts/`).
- **Resource Pack tự động & đa phiên bản:** Tự sinh `pack.mcmeta` (`min_format: 84`, `max_format: 120`), ẩn duy nhất kênh BossBar được cấu hình (`WHITE` mặc định), kèm **HTTP server nhúng (JDK 25 Virtual Threads)** để tự phát pack cho người chơi.
- **Web Visual Editor 3.0 tự host (`/atui editor`):** Trình thiết kế giao diện kéo-thả trực tiếp trên trình duyệt (chạy ngay trên HTTP server nhúng của plugin, không phụ thuộc dịch vụ ngoài), hỗ trợ đủ **10 loại phần tử** (gồm `radial_gauge`, `item_icon`, `gif`, `player_head`, `minimap`), bật/tắt **Adaptive Glass (Ngày/Đêm)**, **bộ chuyển 4 bối cảnh thực tế** (`Trời nắng / Tuyết`, `Hoàng hôn`, `Đêm sao`, `Rừng rậm`), căn lề nhanh theo Canvas, tạo trang từ mẫu, tải font Tiếng Việt SIL OFL, upload PNG/GIF và bấm **Save & Publish Live**.
- **Thẩm mỹ True iOS 26 Clear Liquid Glass (`AssetBaker` v3.0):** Thiết kế lại toàn diện theo phong cách **iOS 26 Light / Clear Glass** — đường cong **Apple Squircle G2** liên tục & bo góc đồng tâm, vật lý **Fresnel thật** (tâm trong veo hơn viền để thấy cảnh game phía sau), **viền sáng định hướng + tán sắc lăng kính siêu mảnh** (bỏ hoàn toàn viền nhựa 4 cạnh), bóng đổ Gaussian 2-pass thanh thoát, nút kính trung tính + nút tròn `✕` + thanh **Segmented Glass Capsule**, **Hover Shimmer 6 khung hình**, **Glass Press Bloom 140ms** và **Scroll Indicator Pill (`● ○`)**.
- **Adaptive Glass (Ngày / Đêm) & iOS Dynamic Island:** HUD hỗ trợ `adaptive-glass: true` tự đọc độ sáng trời & thời gian trong game để tự động chuyển giữa **iOS Clear Light** (ban ngày sáng) và **Clear Dark Crystal** (đêm / hang tối / Nether / End), kèm thanh **Dynamic Island HUD** (`dynamic_island.yml`) nổi trên đỉnh màn hình và **Spring Physics** đàn hồi nhẹ khi mở giao diện.
- **Vòng tròn chỉ số Apple Fitness (`type: radial_gauge`):** Phần tử vòng tròn kính pha lê HiDPI 2× với tâm kính trong sáng thích ứng (`glass-center`), cung chuyển sắc mượt, ánh phản chiếu sống cung, chấm ngọc sáng đầu cung và chuyển động **smooth lerp** thời gian thực.
- **Smooth Motion Engine (`MotionTracker`):** Thanh `progress_bar` trượt mượt (**smooth lerp**) + **Trailing Damage Bar** (vệt tụt máu trắng-vàng tụt chậm kiểu RPG có 180ms hit-stop) + **vạch chia đốt** (`segments:`) + hiệu ứng **trượt mở màn hình mượt 180ms**.
- **Shop Kinh tế Thực chiến (`EconomyBridge` — Vault / PlayerPoints / Ví tích hợp):** Tự móc nối với **Vault / VaultUnlocked** & **PlayerPoints** (kèm ví bền vững tích hợp sẵn khi chưa cài Vault để cửa hàng chạy thật 100% ngay lập tức), cung cấp `%economy_formatted%`, `%vault_balance%`, lệnh `/atui eco` và các action mua/bán vật phẩm thật: `[take_money]`, `[give_money]`, `[take_points]`, `[give_item]` (hỗ trợ tên màu + Enchantment), `[take_item]` (thu mua khoáng sản).
- **Trang bị Túi đồ Sống (`slot: helmet | chestplate | leggings | boots | hand | offhand | 0..35`):** Phần tử `type: item_icon` đọc trực tiếp trang bị & túi đồ đang mặc/cầm thời gian thực (không cần đóng gói lại pack), tự vẽ đầy đủ 5 cấp giáp + vũ khí + bóng mờ kính khi ô trống và tự động bật lấp lánh phù phép 4 frame (`glint`) khi món đồ thật có Enchant.
- **Biểu tượng Vật phẩm Minecraft (`type: item_icon`):** Tích hợp sẵn 40+ vật phẩm & bộ giáp HiDPI (`diamond_sword`, `netherite_chestplate`, `golden_apple`, `nether_star`, `elytra`, `mace`, `shield`, `totem_of_undying`...), hỗ trợ ảnh PNG riêng, khung ô kính (`slot-frame: true`) và **phát sáng phù phép động 4 frame (`glint: true`)**.
- **Rich Text MiniMessage & 16 Icon Vector màu tích hợp sẵn:** Hỗ trợ đa màu, `<gradient:#a:#b>...</gradient>` từng ký tự ngay trong `text`/`label`/`tooltip`, kèm 16 icon HiDPI nhiều màu (`:heart:`, `:coin:`, `:sword:`, `:shield:`, `:crown:`, `:star:`, `:compass:`, `:clock:`, `:ping:`, `:player:`, `:globe:`, `:bolt:`, `:fire:`, `:trophy:`, `:chest:`, `:spark:`) vẽ bằng vector thuần không làm nặng JAR.
- **Hiệu năng cao (BossBar Frame Diffing & Incremental Pack Cache):** Tự bỏ qua gói tin cập nhật BossBar khi khung hình không đổi, và cache thông minh các ảnh PNG / Font Atlas chưa sửa đổi khi reload hoặc publish.
- **In-Game HUD Editor & Đa bộ màu (`themes`):** Người chơi tự chạy `/atui hud editor` để kéo vị trí HUD trực tiếp bằng chuột, đổi bộ màu (`default`, `neon`, `glass`, `emerald`...) và tự động lưu bền vững vào `plugins/atUI/userdata/<uuid>.yml`.
- **Ảnh động GIF, Avatar đầu người chơi sống, Scroll & Native Text Input:** Giải mã GIF đa khung hình bằng JDK thuần (`type: gif`), render avatar khuôn mặt + lớp mũ 8×8 sống (`type: player_head`), cuộn trang bằng con lăn chuột (`max-scroll` / `%scroll%` / `[scroll]`) và hộp thoại nhập văn bản gốc của Minecraft 26.1+ (`[input]` dùng Paper Dialogs API).
- **Hợp nhất Resource Pack thông minh (`PackMerger`):** Tự động phát hiện và gộp pack của **Nexo, ItemsAdder, Oraxen, CraftEngine** cùng mọi file `.zip` trong `plugins/atUI/merge-packs/` (gộp nối mảng `providers` JSON & `overlays` trong `pack.mcmeta`, không ghi đè mất tài nguyên).
- **Màn hình 3D tương tác trên tường (`/atui screen`):** Đặt bảng UI tương tác trực tiếp trong thế giới 3D bằng `TextDisplay` + `Interaction` entity (hỗ trợ 4 hướng tường, chỉnh tỷ lệ, click trực tiếp từng nút & tự lưu vào `screens.yml`).
- **Live Minimap & Waypoints (`type: minimap`, `/atui waypoint`):** Lấy mẫu địa hình trực tiếp bằng `BlockData#getMapColor()` (chỉ đọc chunk đã nạp, có tạo bóng độ cao, xoay theo hướng nhìn, hiển thị người chơi gần & waypoint ghim viền).
- **Velocity Proxy Pack Sync (chung 1 file JAR):** Thả đúng file `atUI.jar` lên Velocity `4.x` (`velocity-plugin.json`) để tự nhận, gộp pack từ nhiều server backend bằng `PackMerger` và phát 1 pack mạng duy nhất (`/atuiv info|merge|send`).
- **Hỗ trợ Bedrock Edition (Floodgate + Cumulus Forms):** Tự phát hiện người chơi Bedrock (Geyser/Floodgate) không cần hard-dependency, bỏ qua gửi Java resource pack lỗi font, tự chuyển màn hình `SCREEN` & `[input]` sang Cumulus `SimpleForm` / `CustomForm` bản địa và hiển thị tóm tắt HUD gọn qua ActionBar.
- **Phiên màn hình nhiều người chơi (`SharedSession`):** Hỗ trợ cờ `shared: true`, `max-players`, lệnh `/atui invite <page> <player>` (chơi chung thời gian thực, xoay lượt `[next_turn]`, biến chung `[shared_var]`, `[inc_var]`, `[broadcast]`, `[reset_shared]`) kèm trò chơi mẫu **Cờ Ca-rô 3×3 (`tictactoe.yml`)**.
- **Trình tải Font Tiếng Việt theo nhu cầu (`/atui font`):** Giữ file `atUI.jar` siêu nhẹ (~320 KB) nhưng cho phép tải ngay các bộ font Tiếng Việt mã nguồn mở (SIL OFL: Be Vietnam Pro, Chakra Petch, Barlow, Kanit, IBM Plex Mono, VT323, Paytone One) trực tiếp vào `plugins/atUI/fonts/`.
- **Menu tương tác con trỏ mượt (SCREEN mode):** Khóa di chuyển bằng `ArmorStand` ẩn chỉ hiển thị riêng cho người chơi, xoay chuột để di chuyển con trỏ mượt không giật, hỗ trợ hover state, tooltip, âm thanh và click actions.
- **Tích hợp sẵn Placeholder + PlaceholderAPI:** Hỗ trợ sẵn `%player_*%`, `%server_*%`, `%var_*%`, điều kiện `visible-if`, và tự móc nối với `PlaceholderAPI` nếu server có cài.

---

## Yêu cầu build & chạy
- **Server:** Paper / Folia `26.1` – `26.3`
- **Runtime & Build JDK:** **Java 25** (khuyến nghị Eclipse Temurin JDK 25)
- **Build tool:** **Gradle 9.1+** (khuyến nghị Gradle `9.2.1`)

### Cách build file `.jar`
Dự án đã kèm sẵn **Gradle Wrapper (`9.9.3`)**, bạn chỉ cần có **JDK 25**:
```powershell
cd d:\__WS_atUI__\atUI
.\gradlew.bat clean build
```
File plugin hoàn chỉnh sẽ nằm tại `build/libs/atUI-3.1.0.jar`.

---

## Cài đặt nhanh lên Server
1. Chép `atUI-3.1.0.jar` vào thư mục `plugins/` của server Paper `26.1–26.3` (hoặc Velocity `4.x` cho chế độ mạng proxy).
2. Khởi động server để plugin tự tạo `plugins/atUI/config.yml` và **10 trang mẫu iOS 26 Clear Liquid Glass**:
   - HUD (tự thích ứng Ngày/Đêm): `dynamic_island.yml`, `scoreboard.yml`, `status_bar.yml`, `minimap.yml`, `quest_tracker.yml`, `boss_bar_rpg.yml` (`default`, `dark`, `aurora`, `emerald`)
   - SCREEN: `main_menu.yml`, `glass_shop.yml`, `rpg_profile.yml` (3 vòng tròn `radial_gauge`), `tictactoe.yml`
3. Mở `plugins/atUI/config.yml`, đặt `resource-pack.self-host.public-host` thành IP/domain công khai của server (và mở port `8192` TCP, hoặc điền `external-url` nếu tự host ngoài).
4. Vào game và thử:
   - `/atui open main_menu` — mở menu tương tác chuột.
   - `/atui invite tictactoe <player>` — mời người chơi khác đấu Cờ Ca-rô 3×3 trực tiếp trên màn hình.
   - `/atui font download bevietnam` — tải font Tiếng Việt Be Vietnam Pro (OFL) theo nhu cầu.
   - `/atui hud editor` — kéo thả vị trí và đổi theme HUD trực tiếp trong game.
   - `/atui reload` — nạp lại cấu hình, trang YAML và đóng gói lại resource pack ngay khi đang chạy.

---

## Lệnh & Quyền

| Lệnh | Mô tả | Quyền |
|---|---|---|
| `/atui open <page> [player]` | Mở HUD hoặc Screen UI | `atui.command.open` / `atui.command.open.others` |
| `/atui close [page] [player]` | Đóng Screen hoặc HUD | `atui.command.close` / `atui.command.close.others` |
| `/atui hud <editor\|on\|off\|toggle\|theme\|move\|reset\|list> [id]` | Tùy chỉnh vị trí, theme và bật/tắt HUD cá nhân | `atui.command.hud` |
| `/atui sensitivity <0.2-3.0>` | Chỉnh độ nhạy con trỏ UI | `atui.command.sensitivity` |
| `/atui list` | Liệt kê các trang đã tải | `atui.command.list` |
| `/atui pack <info\|rebuild\|send\|check\|plugins\|sync>` | Quản lý, kiểm tra, gộp & đồng bộ pack lên Velocity | `atui.command.pack` |
| `/atui screen <place\|remove\|list\|reload>` | Đặt và quản lý màn hình 3D trên tường | `atui.command.screen` |
| `/atui waypoint <add\|remove\|list>` | Đánh dấu vị trí cá nhân & server trên Minimap | `atui.command.waypoint` |
| `/atui invite <page> <player> \| accept \| decline` | Mời người chơi tham gia màn hình nhiều người (`shared: true`) | `atui.command.invite` |
| `/atui font <list\|download> [preset]` | Xem & tải font Tiếng Việt OFL vào `plugins/atUI/fonts/` | `atui.command.font` |
| `/atui eco <balance\|give\|take\|set> [player] [amount]` | Quản lý số dư tiền tệ người chơi (Vault hoặc Ví atUI) | `atui.command.eco` |
| `/atui editor [open\|status\|revoke]` | Mở Web Visual Editor tự host | `atui.command.editor` |
| `/atui reload` | Reload config, pages & rebuild pack | `atui.command.reload` |

---

## Cú pháp định nghĩa trang YAML (`plugins/atUI/pages/*.yml`)

Mỗi trang dùng hệ tọa độ canvas chuẩn `480×270` (`x=0, y=0` ở góc trên bên trái):
- **Loại phần tử (`type`):**
  - `panel`: `x, y, width, height, color, gradient-end, border-color, border-width, radius, shadow`
  - `image`: `x, y, width, height, source` (file PNG trong `plugins/atUI/images/`), `radius`
  - `gif`: `x, y, width, height, source` (file GIF động trong `plugins/atUI/images/`), `radius, max-frames, speed`
  - `player_head`: `x, y, size` (bội số của 8: `8/16/24/32`), `hat` (hiển thị lớp mũ skin)
  - `text`: `x, y, width, text, font, size, align (LEFT|CENTER|RIGHT), color, bold, shadow`
  - `progress_bar`: `x, y, width, height, value, max, background-color, fill-color, fill-end-color, border-color, radius, steps, segments, trailing`
  - `radial_gauge`: `x, y, size, value, max, track-color, fill-color, fill-end-color, thickness, steps, glass-center`
  - `item_icon`: `x, y, size, material, slot (helmet|chestplate|leggings|boots|hand|offhand|0..35), glint, slot-frame, texture`
  - `button`: `x, y, width, height, label, size, color, hover-color, border-color, hover-border-color, radius, tooltip, sound, on-click`
- **Điều kiện hiển thị (`visible-if`):** Hỗ trợ biểu thức ghép `&&`, `||`, `!`, ngoặc `(...)`, `contains`, và so sánh `==`, `!=`, `>=`, `<=`, `>`, `<` (ví dụ: `"%var_tab% == shop && %player_level% >= 10"`).
- **Hành động `on-click` (có thể nối nhiều hành động bằng `;`):**
  - `[take_money] <amount> | <onSuccessChain> [| <onFailChain>]` — trừ tiền thật qua Vault / Ví atUI
  - `[give_money] <amount>` — cộng tiền thật cho người chơi
  - `[take_points] <points> | <onSuccessChain> [| <onFailChain>]` — trừ điểm PlayerPoints
  - `[give_item] <material> [amount] [ench:<key>:<lvl>,...] [name:<MiniMessage>]` — trao vật phẩm thật vào túi đồ
  - `[take_item] <material> <amount> | <onSuccessChain> [| <onFailChain>]` — kiểm tra & thu mua vật phẩm trong túi đồ
  - `[player] <command>` — chạy lệnh dưới quyền người chơi
  - `[console] <command>` — chạy lệnh dưới quyền console
  - `[open] <page_id>` — mở trang khác
  - `[close]` — đóng màn hình hiện tại
  - `[toggle_hud] <hud_id>` — bật/tắt HUD
  - `[set_var] <key> <value>` — đặt biến phiên (`%var_<key>%`)
  - `[if] <condition> | <thenAction> [| <elseAction>]` — rẽ nhánh hành động theo điều kiện ghép
  - `[stop_if] <condition> [| <actionOnStop>]` — dừng chuỗi hành động nếu điều kiện đúng
  - `[confirm] <title> | <content> | <yesLabel> | <noLabel> | <yesAction>` — mở hộp thoại xác nhận (Paper Dialog trên Java, Cumulus `ModalForm` trên Bedrock)
  - `[shared_var] <key> <value>` — đặt biến dùng chung của phiên nhiều người (`%shared_var_<key>%`)
  - `[inc_var] <key> [delta]` — tăng/giảm biến số (cá nhân hoặc phiên chung)
  - `[next_turn]` — chuyển lượt sang người chơi kế tiếp trong phiên chung (`%shared_turn%`, `%shared_is_turn%`, `%shared_symbol%`)
  - `[reset_shared]` — xóa sạch trạng thái ván chơi chung & đặt lại lượt về chủ phòng
  - `[broadcast] <minimessage>` — gửi thông báo MiniMessage tới mọi người trong phiên chung
  - `[scroll] <+1|-1|index>` — cuộn trang màn hình (`%scroll%`, `%scroll_page%`)
  - `[input] <var> | <title> | <label> | [initial] | [nextAction]` — mở hộp thoại nhập chữ gốc (Paper 26.1+ Dialogs API)
  - `[message] <minimessage>` — gửi tin nhắn định dạng MiniMessage
  - `[sound] <sound_key> [volume] [pitch]` — phát âm thanh

---

## Developer API (`dev.atui.api.AtUiApi`)

```java
AtUiApi.get().ifPresent(api -> {
    // Đăng ký action tùy chỉnh [reward]
    api.registerActionHandler("reward", (player, page, arg) -> {
        player.giveExp(50);
    });

    // Đăng ký placeholder %rpg_mana%
    api.registerPlaceholderProvider("rpg", (player, key) -> {
        return key.equals("mana") ? "120" : null;
    });

    // Mở giao diện cho người chơi
    api.openPage(player, "main_menu");
});
```
