// Tạo icon PNG (đồng hồ đo dạng vòng cung) không cần thư viện ngoài.
// Chạy: npm run icons
import { deflateSync } from "node:zlib";
import { mkdirSync, writeFileSync } from "node:fs";

const BG = [0x1c, 0x1b, 0x1a];
const TRACK = [0x3a, 0x38, 0x34];
const ARC = [0xe0, 0x82, 0x5a];
const DOT = [0xf1, 0xef, 0xea];

const crcTable = Array.from({ length: 256 }, (_, n) => {
  let c = n;
  for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
  return c >>> 0;
});
const crc32 = (buf) => {
  let c = 0xffffffff;
  for (const b of buf) c = crcTable[(c ^ b) & 0xff] ^ (c >>> 8);
  return (c ^ 0xffffffff) >>> 0;
};
function chunk(type, data) {
  const len = Buffer.alloc(4);
  len.writeUInt32BE(data.length);
  const td = Buffer.concat([Buffer.from(type), data]);
  const crc = Buffer.alloc(4);
  crc.writeUInt32BE(crc32(td));
  return Buffer.concat([len, td, crc]);
}
function png(size, rgb) {
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(size, 0);
  ihdr.writeUInt32BE(size, 4);
  ihdr[8] = 8; ihdr[9] = 2; // 8-bit RGB
  const raw = Buffer.alloc((size * 3 + 1) * size);
  for (let y = 0; y < size; y++) {
    raw[y * (size * 3 + 1)] = 0;
    rgb.copy(raw, y * (size * 3 + 1) + 1, y * size * 3, (y + 1) * size * 3);
  }
  return Buffer.concat([
    Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    chunk("IHDR", ihdr),
    chunk("IDAT", deflateSync(raw, { level: 9 })),
    chunk("IEND", Buffer.alloc(0)),
  ]);
}

// scale: tỉ lệ kích thước hình so với icon (maskable cần nhỏ hơn để nằm trong vùng an toàn)
function draw(size, scale) {
  const SS = 4; // supersampling để khử răng cưa
  const out = Buffer.alloc(size * size * 3);
  const R = size * 0.27 * scale;
  const W = size * 0.075 * scale;
  const cx = size / 2, cy = size / 2 + R * 0.12; // vòng cung hở đáy nên hạ tâm xuống chút cho cân
  const c = cx;
  const START = 135, SWEEP = 270, FILL = 0.68; // vòng cung 270°, tô 68%
  const dotR = W * 0.62;
  const fillEnd = ((START + SWEEP * FILL) * Math.PI) / 180;
  const dotX = cx + R * Math.cos(fillEnd), dotY = cy + R * Math.sin(fillEnd);

  for (let y = 0; y < size; y++) {
    for (let x = 0; x < size; x++) {
      let acc = [0, 0, 0];
      for (let sy = 0; sy < SS; sy++) {
        for (let sx = 0; sx < SS; sx++) {
          const px = x + (sx + 0.5) / SS, py = y + (sy + 0.5) / SS;
          const dx = px - cx, dy = py - cy;
          const r = Math.hypot(dx, dy);
          let col = BG;
          if (Math.abs(r - R) <= W / 2) {
            let ang = (Math.atan2(dy, dx) * 180) / Math.PI;
            let rel = (ang - START + 720) % 360;
            if (rel <= SWEEP) col = rel <= SWEEP * FILL ? ARC : TRACK;
          }
          if (Math.hypot(px - dotX, py - dotY) <= dotR) col = DOT;
          acc[0] += col[0]; acc[1] += col[1]; acc[2] += col[2];
        }
      }
      const i = (y * size + x) * 3;
      out[i] = Math.round(acc[0] / (SS * SS));
      out[i + 1] = Math.round(acc[1] / (SS * SS));
      out[i + 2] = Math.round(acc[2] / (SS * SS));
    }
  }
  return png(size, out);
}

mkdirSync("public/icons", { recursive: true });
writeFileSync("public/icons/icon-192.png", draw(192, 1));
writeFileSync("public/icons/icon-512.png", draw(512, 1));
writeFileSync("public/icons/apple-touch-icon.png", draw(180, 1));
writeFileSync("public/icons/icon-maskable-512.png", draw(512, 0.8));
console.log("Đã tạo icon trong public/icons/");
