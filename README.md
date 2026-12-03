# Claude Usage

PWA nhỏ chạy trên điện thoại để xem mức sử dụng gói **Claude Pro/Max** gần như theo thời gian thực: giới hạn phiên 5 giờ và giới hạn tuần, kèm đếm ngược tới lúc reset. Hỗ trợ nhiều tài khoản, chuyển qua lại và đăng xuất từng tài khoản.

> Đây là dự án cá nhân, **không phải sản phẩm chính thức của Anthropic**. App dùng luồng OAuth và endpoint usage không được công bố chính thức, nên có thể ngừng hoạt động bất cứ lúc nào nếu Anthropic thay đổi.

## Cách hoạt động

```
[PWA trên điện thoại] ──► [Cloudflare Pages Functions (proxy)] ──► [Anthropic OAuth + /api/oauth/usage]
```

- **Đăng nhập:** OAuth PKCE với redirect thủ công. App mở trang đăng nhập Claude, Claude hiện một mã, người dùng dán mã vào app. App chỉ xin scope `user:profile`, nên token **không dùng để gọi model được**.
- **Token** chỉ lưu trong `localStorage` trên thiết bị và được làm mới tự động bằng refresh token.
- **Proxy** (`functions/api/*`) tồn tại để vượt CORS. Proxy chỉ chuyển tiếp tới đúng 2 endpoint cố định của Anthropic, không lưu và không ghi log token, và chỉ nhận request từ chính domain của app.
- **Cập nhật số liệu:** mỗi 60 giây khi app đang mở, cập nhật ngay khi mở lại app, tự giãn nhịp khi bị giới hạn tần suất (429), dừng khi app chạy nền.

## Cấu trúc

| Đường dẫn | Nội dung |
|---|---|
| `public/` | PWA: `index.html`, `app.js`, `style.css`, manifest, service worker, icon, `_headers` (CSP) |
| `functions/api/token.js` | `POST /api/token`: đổi mã lấy token và làm mới token |
| `functions/api/usage.js` | `GET /api/usage`: lấy usage |
| `lib/anthropic.js` | Cấu hình OAuth dùng chung cho proxy |
| `scripts/make-icons.mjs` | Tạo icon PNG |
| `spike/oauth-test.mjs` | Script dòng lệnh để kiểm tra luồng OAuth và usage |

## Chạy và deploy

Cần Node.js 18 trở lên và một tài khoản Cloudflare (gói miễn phí là đủ).

```bash
npm install
npx wrangler login

npm run dev       # chạy local tại http://127.0.0.1:8788
npm run deploy    # deploy lên Cloudflare Pages
```

Lần đầu tự deploy, hãy tạo project trước (đổi `name` trong `wrangler.toml` nếu tên đã có người dùng):

```bash
npx wrangler pages project create check-claude-usage --production-branch main
```

## Cài lên điện thoại

- **Android (Chrome):** menu ⋮ → *Cài đặt ứng dụng* / *Thêm vào màn hình chính*
- **iPhone (Safari):** nút Chia sẻ → *Thêm vào MH chính*

## Lưu ý

- Đăng xuất chỉ xoá token khỏi app. Muốn thêm một tài khoản Claude khác, hãy đăng xuất claude.ai trên trình duyệt trước, hoặc dùng nút *Copy link đăng nhập* rồi mở link trong tab ẩn danh.
- Đổi domain sẽ khiến người dùng phải cài lại app và đăng nhập lại, vì dữ liệu lưu trên máy gắn với domain.
