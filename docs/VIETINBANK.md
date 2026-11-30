# VietinBank: QR tự tạo và notify-bill 1200/1210

Triển khai theo mục 2.2.1 tài liệu **Thông báo biến động số dư OpenAPI Techspec v1.0** do khách hàng cung cấp. Luồng:

1. Tạo đơn như hiện tại; giữ kho/voucher tối đa 15 phút.
2. `POST /api/public/orders/{accessToken}/vietinbank` (CSRF như các API public tạo đơn) chọn VietinBank, tạo duy nhất một mã `VTB` + 20 ký tự hex in hoa cho đơn. Response có số tiền, tài khoản, tên chủ tài khoản, nội dung và hạn thanh toán. Retry không đổi mã/tài khoản/số tiền đã lưu.
3. `GET /api/public/orders/{accessToken}/vietinbank/image` trả PNG QR chuyển khoản **tự tạo bằng Java/ZXing**, không gọi nhà cung cấp QR bên ngoài. Payload NAPAS/EMV: BIN `970415`, chuyển tới tài khoản (`QRIBFTTA`), VND, số tiền và purpose `62/08` chứa đúng mã thanh toán; CRC-16/CCITT-FALSE. Tên chủ tài khoản hiển thị trên giao diện, không phải thành phần được bảo đảm trong payload QR.
4. Khách chuyển tiền; ngân hàng gọi `POST /api/vietinbank/notify-bill`. Alias đúng URL mẫu trong tài liệu: `POST /partner-server/api/v1/notify-bill`. Cả hai dùng cùng bộ xử lý, không cần cookie/CSRF nhân viên.
5. Xác thực chữ ký, lưu biên nhận, đối chiếu và ghi nhận thanh toán + cấp vé + dùng voucher + xếp hàng gửi email **trong cùng transaction**. Giao diện đang polling đơn tự chuyển sang vé sau khi PAID.

Khi bật `VIETINBANK_ENABLED=true`, đơn mới ưu tiên VietinBank; đơn đã chọn VietQR vẫn sử dụng VietQR. Không cho thay phương thức sau khi tạo QR; muốn đổi cần hủy đơn chờ và tạo lại. Tiền mặt vẫn dùng cho đơn tại quầy chưa chọn chuyển khoản. Báo cáo kinh doanh lưu `payment_method=VIETINBANK`; trang Đối soát chuyển khoản hiển thị cả hai nguồn, tối đa 200 bản tin gần nhất mỗi nguồn.

## Ký request và response

RSA 2048 bit trở lên, **SHA256withRSA (PKCS#1 v1.5)**, UTF-8, chữ ký Base64 tiêu chuẩn:

```
Request:  transId + transTime + custCode + amount + bankTransId + remark
Response: transId + errorCode + errorDesc
```

Không có dấu phân cách; null/vắng mặt là chuỗi rỗng. Không trim, đổi hoa/thường hoặc bỏ dấu các giá trị trước khi kiểm tra chữ ký. `amount` nhận dưới dạng chuỗi chữ số, không dấu phân cách, không phần lẻ. `transTime` là thời gian Việt Nam (`Asia/Ho_Chi_Minh`), định dạng 24 giờ `yyyyMMddHHmmss` theo ví dụ 14:06:34 của tài liệu. `sendBankId/sendBranchId` cho phép 8 ký tự vì bản tin mẫu có 8 dù bảng ghi 6. Khóa công khai ngân hàng: X.509 `.cer` DER/PEM hoặc PEM `PUBLIC KEY`; khóa riêng đối tác: PKCS#8 DER/PEM `PRIVATE KEY`. Khóa PKCS#1 `RSA PRIVATE KEY` hoặc khóa có mật khẩu cần chuyển sang PKCS#8 trước khi cấu hình. Không đưa khóa riêng vào git.

Tài liệu này không yêu cầu client-id/client-secret cho callback gửi **từ ngân hàng đến đối tác**; phần đầu mô tả các header đó cho chiều đối tác gọi API ngân hàng. Callback này xác thực bằng chữ ký RSA. Nếu hai bên bổ sung mTLS hoặc xác thực header trong hợp đồng kết nối, cấu hình tại gateway/reverse proxy trước khi chạy thật.

## Đối chiếu để tự động xuất vé

- `providerId` khớp cấu hình, chữ ký hợp lệ.
- `transType` nằm trong `VIETINBANK_CREDIT_TYPES`. Mặc định chỉ `C`; `D` và `O` không được cấu hình làm ghi có. Tài liệu mô tả `1`, `2`/`COLLECTION`, `3` theo hình thức xử lý, không tách rõ chiều tiền. Chỉ bổ sung các giá trị này sau khi VietinBank xác nhận đó là thông báo **tiền vào** trong dịch vụ đã đăng ký; ví dụ `C,2,COLLECTION,3`.
- `currencyCode=VND`, `recvAcctId` khớp tài khoản đã lưu của đơn. Không suy tài khoản nhận từ `recvVirtualAcctId`; luồng này dùng tài khoản thật, chưa đăng ký VA với ngân hàng.
- Lấy đúng mã thanh toán từ **custCode được ký** hoặc một token riêng trong **remark được ký**. Không lấy mã chỉ từ trường VA vì VA không nằm trong chuỗi ký của mục 2.2.1. Từ chối nội dung chứa nhiều mã; không dùng substring, số tiền hay số điện thoại để đoán đơn.
- Số tiền đúng bằng tổng đơn; không cộng dồn các lần chuyển thiếu, không tự xuất vé khi thừa tiền.
- Thời gian giao dịch không trước lúc tạo QR quá 5 phút, không vượt thời gian hiện tại quá 5 phút. Đơn/voucher/kho phải còn hợp lệ **khi xử lý**; tiền đến muộn hoặc retry sau hạn không tự khôi phục đơn, phải đối soát.

**Giới hạn của hợp đồng ký:** providerId, transType, tài khoản nhận và currencyCode không nằm trong chữ ký theo tài liệu. Chúng vẫn được đối chiếu nhưng cần bảo vệ đường truyền bằng HTTPS, chỉ mở callback cho kết nối ngân hàng (allowlist IP chính thức/mTLS theo thỏa thuận). Không coi chữ ký hiện tại là bảo vệ toàn bộ JSON. Cần chốt với VietinBank cách đưa mã `VTB...` vào remark/custCode và bộ transType ghi có khi UAT.

## Phản hồi và retry

HTTP 200 cho bản tin xử lý được, response JSON gồm đúng `transId`, `providerId`, `errorCode`, `errorDesc`, `signature`. Các mã theo bảng 2.4 (phần field dẫn nhầm tới 3.3):

| Mã | Kết quả |
|---|---|
| 00 | Đã ghi nhận thanh toán; retry giống dữ liệu trả lại 00, không cấp vé thêm |
| 01 | Không xác thực được chữ ký, không ghi nhận thanh toán |
| 02 | Sai mã đối tác hoặc không tìm thấy mã thanh toán |
| 03 | Đã lưu REVIEW: sai số tiền/tài khoản/tiền tệ/loại giao dịch/thời gian, đơn hết hạn/hủy/đã trả tiền, thiếu kho hoặc voucher lỗi |
| 05 | Cùng providerId/transId nhưng dữ liệu giao dịch thay đổi; không ghi đè giao dịch gốc, có audit |
| 99 | JSON/field sai hoặc lỗi hệ thống; lỗi transaction rollback, ngân hàng có thể retry |

Theo tài liệu, ngân hàng retry 5 phút/lần, tối đa thêm 3 lần; cùng transId. Unique `(provider_id,trans_id)` trong DB và khóa callback ngăn xử lý đồng thời hai lần. msgId có thể thay đổi khi retry; hash so sánh các trường tài chính/định tuyến, không so chữ ký hay msgId. Retry bản tin REVIEW trả lại mã lỗi đã lưu; không tự thử áp dụng lại sau khi sửa đơn. Hai giao dịch khác transId cùng trả cho một đơn: giao dịch thứ hai vào REVIEW, không cấp vé thêm.

Khi tắt cấu hình callback trả HTTP 503, không báo 00 và không ký bằng khóa giả. Malformed JSON thiếu định danh trả 99 với transId rỗng (không thể echo trường chưa đọc được). Lỗi DB/commit không ghi nhận thành công; trả 99 để retry. API đối soát chỉ ADMIN:

```
GET /api/admin/vietinbank/receipts
```

Ledger lưu payload đã xác thực trong DB để đối soát; API danh sách chỉ trả các thông tin cần hiển thị, không xuất chữ ký/payload đầy đủ. Bản tin chữ ký sai hoặc providerId sai bị từ chối trước ledger nghiệp vụ. Hạn chế truy cập DB/bản sao lưu vì có thông tin ngân hàng và khách hàng.

## Cấu hình và triển khai

Tắt VietQR cho đơn mới bằng `VIETQR_ENABLED=false` sau khi xử lý xong đơn VietQR cũ. Bật VietinBank chỉ sau khi ngân hàng cấp providerId và trao đổi khóa:

```dotenv
VIETINBANK_ENABLED=true
VIETINBANK_PROVIDER_ID=9111
VIETINBANK_RECEIVING_ACCOUNT=TAI_KHOAN_DA_DANG_KY
VIETINBANK_ACCOUNT_NAME=TEN_CHU_TAI_KHOAN
VIETINBANK_CREDIT_TYPES=C
VIETINBANK_BANK_PUBLIC_KEY_FILE=/run/secrets/vietinbank/bank.cer
VIETINBANK_PARTNER_PRIVATE_KEY_FILE=/run/secrets/vietinbank/partner-private.pem
```

`9111` là ví dụ tài liệu, phải thay bằng mã được cấp. Tài khoản là chuỗi số tối đa 19 ký tự để tương thích QR, giữ nguyên số 0 đầu. Compose mount `./secrets/vietinbank` read-only vào `/run/secrets/vietinbank`; đường dẫn khác cần sửa mount tương ứng. Windows chạy JAR đặt biến môi trường trỏ đến file `.cer` và `.pem` trên ổ đĩa. Không cần cấu hình client-id/client-secret khi chỉ nhận notify. Ứng dụng kiểm tra khóa lúc startup khi bật tính năng; khóa thiếu/sai làm startup thất bại thay vì nhận callback không xác thực.

Nâng cấp cả backend/frontend; Flyway chạy **V20** tạo bảng intent và receipt riêng, không sửa bản tin VietQR cũ. Với Nginx ngoài Compose, giữ `/api/` proxy như hiện tại hoặc thêm exact location cho `/partner-server/api/v1/notify-bill` nếu đăng ký alias đó. URL đưa ngân hàng: `https://TEN_MIEN/api/vietinbank/notify-bill`.

QR tự tạo không có cơ chế thu hồi tại ngân hàng: sau 15 phút VTicket dừng nhận thanh toán tự động nhưng khách vẫn có thể dùng ảnh QR cũ để chuyển tiền. Khoản đến muộn vào đối soát; UAT phải kiểm tra tình huống này. Cần thử quét QR trên app VietinBank và ít nhất một app ngân hàng khác, kiểm tra đúng tài khoản/tên người nhận/số tiền/nội dung rồi mới xác nhận chuyển thật. CI chỉ kiểm tra payload/CRC/giải mã PNG và callback mô phỏng; không chứng minh đã kết nối tài khoản thật.

Nguồn đối chiếu QR: NAPAS, Technical Specifications on NAPAS QR Switching v1.5.2, Part IV mục 6.3 (bản phát hành https://vietqr.net/portal-service/download/documents/QR_Format_T%26C_v1.0_VN_092021.pdf và bản lưu https://www.kiemtrabank.com/documents/QR_Format_T%26C_v1.5.2_EN_102022.pdf). BIN VietinBank 970415 đối chiếu danh sách ngân hàng tại https://api.vietqr.io/v2/banks.
