// A minimal ZIP writer: stored entries (images are already compressed), UTF-8 names.

const CRC_TABLE = (() => {
  const table = new Uint32Array(256);
  for (let n = 0; n < 256; n++) {
    let c = n;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    table[n] = c >>> 0;
  }
  return table;
})();

export function crc32(bytes) {
  let crc = 0xffffffff;
  for (let i = 0; i < bytes.length; i++) crc = CRC_TABLE[(crc ^ bytes[i]) & 0xff] ^ (crc >>> 8);
  return (crc ^ 0xffffffff) >>> 0;
}

const UTF8_NAMES = 0x0800;
const LIMIT = 0xffffffff;
const encoder = new TextEncoder();

function dosTime(date) {
  const time = (date.getHours() << 11) | (date.getMinutes() << 5) | (date.getSeconds() >> 1);
  const day = ((Math.max(date.getFullYear(), 1980) - 1980) << 9) | ((date.getMonth() + 1) << 5) | date.getDate();
  return [time, day];
}

export class ZipWriter {
  constructor(date = new Date()) {
    this.parts = [];
    this.entries = [];
    this.offset = 0;
    [this.time, this.day] = dosTime(date);
  }

  /** Add a file at path ("a/b/c.png") with its bytes (Uint8Array). */
  add(path, bytes) {
    const name = encoder.encode(path);
    const size = bytes.length;
    if (this.offset + 30 + name.length + size > LIMIT || this.entries.length >= 0xffff) {
      throw new Error("ZIP 文件超过 4 GB，无法继续打包。");
    }
    const crc = crc32(bytes);
    const header = new Uint8Array(30 + name.length);
    const view = new DataView(header.buffer);
    view.setUint32(0, 0x04034b50, true);
    view.setUint16(4, 20, true);
    view.setUint16(6, UTF8_NAMES, true);
    view.setUint16(8, 0, true);
    view.setUint16(10, this.time, true);
    view.setUint16(12, this.day, true);
    view.setUint32(14, crc, true);
    view.setUint32(18, size, true);
    view.setUint32(22, size, true);
    view.setUint16(26, name.length, true);
    view.setUint16(28, 0, true);
    header.set(name, 30);
    this.parts.push(header, bytes);
    this.entries.push({ name, crc, size, offset: this.offset });
    this.offset += header.length + size;
  }

  /** The finished archive. */
  blob() {
    const directory = [];
    let directorySize = 0;
    for (const entry of this.entries) {
      const record = new Uint8Array(46 + entry.name.length);
      const view = new DataView(record.buffer);
      view.setUint32(0, 0x02014b50, true);
      view.setUint16(4, 20, true);
      view.setUint16(6, 20, true);
      view.setUint16(8, UTF8_NAMES, true);
      view.setUint16(10, 0, true);
      view.setUint16(12, this.time, true);
      view.setUint16(14, this.day, true);
      view.setUint32(16, entry.crc, true);
      view.setUint32(20, entry.size, true);
      view.setUint32(24, entry.size, true);
      view.setUint16(28, entry.name.length, true);
      view.setUint32(42, entry.offset, true);
      record.set(entry.name, 46);
      directory.push(record);
      directorySize += record.length;
    }
    if (this.offset + directorySize + 22 > LIMIT) throw new Error("ZIP 文件超过 4 GB，无法继续打包。");
    const end = new Uint8Array(22);
    const view = new DataView(end.buffer);
    view.setUint32(0, 0x06054b50, true);
    view.setUint16(8, this.entries.length, true);
    view.setUint16(10, this.entries.length, true);
    view.setUint32(12, directorySize, true);
    view.setUint32(16, this.offset, true);
    return new Blob([...this.parts, ...directory, end], { type: "application/zip" });
  }
}

/** Entries of a stored ZIP (for tests): [{ path, bytes }]. */
export function readZip(buffer) {
  const bytes = new Uint8Array(buffer);
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  let end = bytes.length - 22;
  while (end >= 0 && view.getUint32(end, true) !== 0x06054b50) end--;
  if (end < 0) throw new Error("not a ZIP file");
  const count = view.getUint16(end + 10, true);
  let cursor = view.getUint32(end + 16, true);
  const decoder = new TextDecoder();
  const entries = [];
  for (let i = 0; i < count; i++) {
    if (view.getUint32(cursor, true) !== 0x02014b50) throw new Error("bad central directory");
    const crc = view.getUint32(cursor + 16, true);
    const size = view.getUint32(cursor + 24, true);
    const nameLength = view.getUint16(cursor + 28, true);
    const extra = view.getUint16(cursor + 30, true);
    const comment = view.getUint16(cursor + 32, true);
    const offset = view.getUint32(cursor + 42, true);
    const path = decoder.decode(bytes.subarray(cursor + 46, cursor + 46 + nameLength));
    const localName = view.getUint16(offset + 26, true);
    const localExtra = view.getUint16(offset + 28, true);
    const start = offset + 30 + localName + localExtra;
    const data = bytes.slice(start, start + size);
    if (crc32(data) !== crc) throw new Error(`CRC mismatch: ${path}`);
    entries.push({ path, bytes: data });
    cursor += 46 + nameLength + extra + comment;
  }
  return entries;
}
