const fs = require("fs");
const path = require("path");
const zlib = require("zlib");

const rootDir = path.resolve(__dirname, "..");
const publicDir = path.join(rootDir, "public");
const webDir = path.join(__dirname, "web");
const buildDir = path.join(__dirname, "build");

fs.mkdirSync(webDir, { recursive: true });
fs.mkdirSync(buildDir, { recursive: true });

const webFiles = ["index.html", "privacy.html", "app.js", "styles.css"];
for (const file of webFiles) {
  const src = path.join(publicDir, file);
  const dest = path.join(webDir, file);
  if (fs.existsSync(src)) {
    fs.copyFileSync(src, dest);
  }
}

const iconCandidates = [
  path.join(__dirname, "icon.png"),
  path.join(rootDir, "app", "src", "main", "res", "drawable", "ic_winiso_app_icon.png"),
  path.join(publicDir, "assets", "aistudio", "All_ISO_4fe06882.png")
];

const iconSrc = iconCandidates.find((candidate) => fs.existsSync(candidate));
const iconDest = path.join(buildDir, "icon.png");

if (iconSrc) {
  fs.copyFileSync(iconSrc, iconDest);
} else {
  fs.writeFileSync(iconDest, createFallbackPng(256, 256, [0x13, 0x67, 0x69, 0xff]));
}

console.log("Prepared Windows desktop assets from", publicDir);

function createFallbackPng(width, height, rgba) {
  const signature = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]);
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(width, 0);
  ihdr.writeUInt32BE(height, 4);
  ihdr[8] = 8; // bit depth
  ihdr[9] = 6; // RGBA

  const rowSize = 1 + width * 4;
  const raw = Buffer.alloc(rowSize * height);
  for (let y = 0; y < height; y++) {
    const rowStart = y * rowSize;
    raw[rowStart] = 0;
    for (let x = 0; x < width; x++) {
      const idx = rowStart + 1 + x * 4;
      raw[idx] = rgba[0];
      raw[idx + 1] = rgba[1];
      raw[idx + 2] = rgba[2];
      raw[idx + 3] = rgba[3];
    }
  }

  const idat = zlib.deflateSync(raw);
  return Buffer.concat([
    signature,
    pngChunk("IHDR", ihdr),
    pngChunk("IDAT", idat),
    pngChunk("IEND", Buffer.alloc(0))
  ]);
}

function pngChunk(type, data) {
  const len = Buffer.alloc(4);
  len.writeUInt32BE(data.length, 0);
  const typeBuf = Buffer.from(type, "ascii");
  const crcBuf = Buffer.alloc(4);
  crcBuf.writeUInt32BE(crc32(Buffer.concat([typeBuf, data])), 0);
  return Buffer.concat([len, typeBuf, data, crcBuf]);
}

function crc32(buf) {
  let c = 0xffffffff;
  for (let i = 0; i < buf.length; i++) {
    c ^= buf[i];
    for (let k = 0; k < 8; k++) {
      c = (c >>> 1) ^ (c & 1 ? 0xedb88320 : 0);
    }
  }
  return (c ^ 0xffffffff) >>> 0;
}
