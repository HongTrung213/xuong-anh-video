# Xưởng

App Android sửa ảnh và dựng video trên điện thoại, giao diện tiếng Việt. Không cần tài khoản, không quảng cáo, không dùng mạng: app không xin quyền Internet nên ảnh và video không rời khỏi máy.

## Tải về

Tải file [tai-ve/Xuong.apk](tai-ve/Xuong.apk) (bấm vào file rồi chọn nút tải xuống), sau đó mở trên điện thoại. Cần Android 10 trở lên. Lần đầu máy sẽ hỏi có cho cài app từ nguồn này không, chọn cho phép.

## Tự động bằng AI

Các mô hình nằm sẵn trong app và chạy ngay trên máy, không cần mạng.

- **Tự làm video**: chọn một loạt ảnh, video và một bài nhạc. App bỏ ảnh mờ và ảnh trùng, chọn đoạn đẹp có mặt người, xếp theo giờ chụp, cắt theo nhịp rồi thêm chuyển cảnh và màu. Kết quả mở ra trên timeline như mọi video khác; bấm Làm bản khác để dựng lại kiểu khác. Cũng có thể chọn nhiều ảnh, video trong Thư viện rồi chia sẻ sang Xưởng.
- **Video**: Phụ đề tự động tiếng Việt, Cắt khoảng lặng, Tách cảnh, Cắt theo nhịp nhạc, Tự căn khung theo mặt, Tự chỉnh màu từng clip hoặc mọi clip, Xóa nền người, Làm mờ nền
- **Ảnh**: Tự chỉnh, Chỉnh mặt, Làm nét và phóng 2 lần, Tách nền (người hoặc bất kỳ vật nào), Xóa vật

## Sửa ảnh

- Nhiều lớp như phần mềm chuyên nghiệp: thứ tự, độ trong, 14 kiểu hòa trộn, ẩn, khóa
- 195 màu phim giả lập (Kodak, Fuji, Agfa, CineStill, Polaroid, Lomo, phim điện ảnh, đen trắng), mỗi loại có màu, hạt và quầng sáng riêng. Màu chỉnh bằng mắt theo đặc điểm từng loại, không đo từ phim thật.
- Hạt phim, quầng đỏ halation, kính sương trắng và đen, lọc GND, kính phân cực, tia sao
- Chỉnh mặt: mịn da, sáng da, hồng hào, mờ quầng mắt, môi, gọn mặt, mắt to, mũi gọn, cười nhẹ
- Chỉnh màu riêng từng vùng: hình tròn, dải chuyển, chủ thể, nền hoặc tô tay
- Chồng phơi tối đa 3 lớp
- 15 khung: Instax, Polaroid, phim 35mm, phim 120, viền khay quét, khung dương bản, viền trơn
- 71 hiệu ứng, 36 bộ lọc màu, 14 thanh chỉnh màu; mọi chỉnh sửa đều đổi lại được
- Chữ tiếng Việt với 13 phông và 14 kiểu có sẵn, biểu tượng, hình khối
- Chữ uốn theo nét tự vẽ hoặc nét mẫu
- Ghép 2 đến 9 ảnh vào một khung, máy gợi ý cách xếp giữ trọn khuôn mặt và chủ thể
- Cắt, quay, xoay thẳng, lật
- Sửa tay vùng đã tách bằng đũa thần, tẩy và khôi phục; cọ vẽ
- Lưu JPG hoặc PNG nền trong suốt

## Dựng video

- Nhiều hàng trên timeline: 1 hàng chính, thêm tối đa 4 hàng video hoặc ảnh chồng lên và 6 hàng âm thanh; kéo để đổi thời điểm hoặc đổi hàng
- Video chồng: phóng, xoay, bo góc, chỉnh độ trong, xóa phông xanh
- Ghép video và ảnh, tách, kéo mép để cắt, đổi thứ tự
- Máy quay giả: phóng vào, lùi ra, lia chậm trên ảnh và video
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

Thư viện nghe tiếng nói trong `app/src/main/jniLibs` dựng từ whisper.cpp 1.9.6 bằng `tools/whisper/dung.sh`. Muốn thử nó trên máy tính thì dựng `tools/whisper` cho máy tính rồi thêm `-Pnghe=<thư mục chứa libnghe.so> -Pthu=<thư mục chứa long.wav>` vào lệnh kiểm tra logic. Ảnh kết quả của các mô hình nằm trong `app/build/ai`.

Thêm hiệu ứng mới: viết thêm một khối `//@ mã|Tên|Nhóm|độ mạnh` trong `app/src/main/assets/gl/effects.glsl`. App tự nhận, dùng được cho cả ảnh và video.

Thêm màu phim mới: viết thêm một dòng trong `films.txt` hoặc `films_bw.txt` cùng thư mục, cách ghi nằm ở đầu file.

## Thành phần bên ngoài

AndroidX và Media3 của Google, ONNX Runtime của Microsoft, whisper.cpp. Nguồn và giấy phép của từng mô hình AI nằm trong [giay-phep.txt](app/src/main/assets/ai/giay-phep.txt). Các phông trong `res/font` lấy từ Google Fonts, giấy phép SIL Open Font License 1.1: Be Vietnam Pro, Anton, Bungee, Lobster, Pacifico, Dancing Script, Playfair Display, Charm, Patrick Hand, VT323.
