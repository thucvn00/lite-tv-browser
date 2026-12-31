# LiteTV Browser

Trình duyệt Android TV siêu nhẹ (Kotlin + XML + Android System WebView + Media3 ExoPlayer), tối ưu riêng cho thiết bị **Android 14 · 2 GB RAM**.

## Tính năng chính
- **Con trỏ chuột ảo 60fps** điều khiển bằng D-pad remote + tự cuộn ở mép màn hình.
- **Giữ phím OK để kéo trang bằng D-pad:**
  - *Remote bấm được 2 phím cùng lúc:* Giữ OK + bấm D-pad để kéo trang 4 hướng → thả OK để thoát.
  - *Remote đơn phím:* Giữ OK (~0.3s) rồi thả ra → tự khóa chế độ kéo trang để cuộn bằng D-pad, bấm OK hoặc Back để thoát.
- **Chặn quảng cáo & popup nhẹ trong RAM** (hỗ trợ cả mạng quảng cáo báo chí Việt Nam).
- **Trình phát video native (Media3 ExoPlayer):** Tự phát hiện luồng `.m3u8`/`.mp4` để phát mượt, tua ±10s bằng D-pad.
- **Tìm kiếm giọng nói**, **Chế độ Ẩn danh**, **Chuyển nhanh Mobile/Desktop UA** (mặc định Mobile nhẹ RAM cho Facebook).
- **Chống văng app trên RAM 2 GB:** Chỉ giữ 1 WebView sống, tự phục hồi khi `onRenderProcessGone()`, tự xả cache khi `onTrimMemory()`.

## Build APK tự động bằng GitHub Actions
1. Tạo một repository mới trên GitHub và push thư mục dự án này lên nhánh `main`:
   ```bash
   git init
   git add .
   git commit -m "Initial LiteTV Browser"
   git branch -M main
   git remote add origin https://github.com/<USERNAME>/<REPO>.git
   git push -u origin main
   ```
2. Vào tab **Actions** trên GitHub → chọn workflow **Build Android TV APK** (có thể bấm **Run workflow** bất cứ lúc nào).
3. Khi build xong (~2–3 phút), tải file **`LiteTVBrowser-release-apk`** ở mục **Artifacts** (đã tối ưu dung lượng bằng R8 và ký sẵn để cài trực tiếp lên TV).
4. Cài lên Android TV qua ADB:
   ```bash
   adb install -r app-release.apk
   ```
