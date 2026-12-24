# Xưởng

App Android sửa ảnh và dựng video trên điện thoại, giao diện tiếng Việt. Không cần tài khoản, không quảng cáo, không dùng mạng: app không xin quyền Internet nên ảnh và video không rời khỏi máy.

## Tải về

Tải file [tai-ve/Xuong.apk](tai-ve/Xuong.apk) (bấm vào file rồi chọn nút tải xuống), sau đó mở trên điện thoại. Cần Android 10 trở lên. Lần đầu máy sẽ hỏi có cho cài app từ nguồn này không, chọn cho phép.

## Sửa ảnh

- Nhiều lớp như phần mềm chuyên nghiệp: thứ tự, độ trong, 14 kiểu hòa trộn, ẩn, khóa
- 59 hiệu ứng, 36 bộ lọc màu, 14 thanh chỉnh màu; mọi chỉnh sửa đều đổi lại được
- Chữ tiếng Việt với 13 phông và 14 kiểu có sẵn, biểu tượng, hình khối
- Chữ uốn theo nét tự vẽ hoặc nét mẫu
- Ghép 2 đến 9 ảnh vào một khung
- Cắt, quay, xoay thẳng, lật
- Tự tách người khỏi nền, làm mờ nền, đũa thần, tẩy và khôi phục
- Xóa vật thể thừa, cọ vẽ
- Lưu JPG hoặc PNG nền trong suốt

## Dựng video

- Nhiều hàng trên timeline: 1 hàng chính, thêm tối đa 4 hàng video hoặc ảnh chồng lên và 6 hàng âm thanh; kéo để đổi thời điểm hoặc đổi hàng
- Video chồng: phóng, xoay, bo góc, chỉnh độ trong, xóa phông xanh
- Ghép video và ảnh, tách, kéo mép để cắt, đổi thứ tự
- Tốc độ 0,25 đến 4 lần, âm lượng từng clip
- 18 kiểu chuyển cảnh, dùng chung toàn bộ hiệu ứng và bộ lọc với phần ảnh
- Chữ, phụ đề, nhãn dán, ảnh dán, có hiệu ứng động
- Chữ chạy theo nét tự vẽ hoặc nét mẫu; hiện, lượn sóng, nảy, rơi từng chữ
- Chữ, nhãn dán, ảnh và video chồng di chuyển theo đường tự vẽ
- Thu âm giọng đọc ngay trên timeline (app chỉ xin quyền micro khi bấm Thu âm), dừng hình tại một khung
- Nhạc, giọng nói, tiếng tách ra từ video; có dạng sóng, lặp lại, to nhỏ dần đầu cuối
- Khung 9:16, 16:9, 1:1, 4:5, 3:4, 21:9
- Xuất MP4 từ 720p tới 4K, 24 đến 60 hình/giây

## Tự dựng từ mã nguồn

Cần JDK 17 trở lên và Android SDK 37.

```
./gradlew assembleDebug            # bản thử
./gradlew testDebugUnitTest        # kiểm tra logic
./gradlew connectedDebugAndroidTest -Pabi=x86_64   # kiểm tra trên máy ảo
```

Thêm hiệu ứng mới: viết thêm một khối `//@ mã|Tên|Nhóm|độ mạnh` trong `app/src/main/assets/gl/effects.glsl`. App tự nhận, dùng được cho cả ảnh và video.

## Thành phần bên ngoài

AndroidX, Media3 và ML Kit của Google. Các phông trong `res/font` lấy từ Google Fonts, giấy phép SIL Open Font License 1.1: Be Vietnam Pro, Anton, Bungee, Lobster, Pacifico, Dancing Script, Playfair Display, Charm, Patrick Hand, VT323.
