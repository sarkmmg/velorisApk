import fs from 'fs';
import path from 'path';

export interface ZipEntryInput {
  relativePath: string;
  content: Buffer;
  executable?: boolean;
}

const CRC_TABLE = (() => {
  const table = new Uint32Array(256);
  for (let i = 0; i < 256; i++) {
    let c = i;
    for (let k = 0; k < 8; k++) {
      c = (c & 1) !== 0 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    }
    table[i] = c >>> 0;
  }
  return table;
})();

function crc32(buf: Buffer): number {
  let crc = 0xffffffff;
  for (let i = 0; i < buf.length; i++) {
    crc = CRC_TABLE[(crc ^ buf[i]) & 0xff] ^ (crc >>> 8);
  }
  return (crc ^ 0xffffffff) >>> 0;
}

function sanitizeZipPath(raw: string): string {
  const normalized = raw.replace(/\\/g, '/').replace(/^\/+/, '');
  const parts = normalized.split('/').filter((part) => part.length > 0 && part !== '.');
  if (parts.length === 0 || parts.some((part) => part === '..' || part.includes('\0'))) {
    throw new Error(`Unsafe ZIP entry path: ${raw}`);
  }
  return parts.join('/');
}

/**
 * Builds a standard PKZIP (Store / method 0) buffer from in-memory entries.
 * Zero external dependencies; opens cleanly in Android Studio, macOS Archive Utility, Windows, and unzip.
 */
export function buildZipBuffer(entries: ZipEntryInput[]): Buffer {
  const localParts: Buffer[] = [];
  const centralParts: Buffer[] = [];
  let offset = 0;

  for (const entry of entries) {
    const safePath = sanitizeZipPath(entry.relativePath);
    const nameBuf = Buffer.from(safePath, 'utf8');
    const data = entry.content;
    const crc = crc32(data);
    const unixMode = entry.executable ? 0o100755 : 0o100644;
    const externalAttr = (unixMode << 16) >>> 0;

    // Local file header (30 bytes + filename)
    const localHeader = Buffer.alloc(30);
    localHeader.writeUInt32LE(0x04034b50, 0); // signature
    localHeader.writeUInt16LE(20, 4); // version needed
    localHeader.writeUInt16LE(0x0800, 6); // UTF-8 filename flag
    localHeader.writeUInt16LE(0, 8); // compression: store
    localHeader.writeUInt16LE(0, 10); // mod time
    localHeader.writeUInt16LE(0x5421, 12); // mod date
    localHeader.writeUInt32LE(crc, 14);
    localHeader.writeUInt32LE(data.length, 18);
    localHeader.writeUInt32LE(data.length, 22);
    localHeader.writeUInt16LE(nameBuf.length, 26);
    localHeader.writeUInt16LE(0, 28); // extra len

    localParts.push(localHeader, nameBuf, data);

    // Central directory header (46 bytes + filename)
    const centralHeader = Buffer.alloc(46);
    centralHeader.writeUInt32LE(0x02014b50, 0);
    centralHeader.writeUInt16LE(0x0314, 4); // version made by: Unix (3) + ZIP 2.0 (20)
    centralHeader.writeUInt16LE(20, 6); // version needed
    centralHeader.writeUInt16LE(0x0800, 8); // UTF-8
    centralHeader.writeUInt16LE(0, 10); // store
    centralHeader.writeUInt16LE(0, 12);
    centralHeader.writeUInt16LE(0x5421, 14);
    centralHeader.writeUInt32LE(crc, 16);
    centralHeader.writeUInt32LE(data.length, 20);
    centralHeader.writeUInt32LE(data.length, 24);
    centralHeader.writeUInt16LE(nameBuf.length, 28);
    centralHeader.writeUInt16LE(0, 30);
    centralHeader.writeUInt16LE(0, 32);
    centralHeader.writeUInt16LE(0, 34);
    centralHeader.writeUInt16LE(0, 36);
    centralHeader.writeUInt32LE(externalAttr, 38);
    centralHeader.writeUInt32LE(offset, 42);

    centralParts.push(centralHeader, nameBuf);
    offset += localHeader.length + nameBuf.length + data.length;
  }

  const centralDirBuf = Buffer.concat(centralParts);
  const eocd = Buffer.alloc(22);
  eocd.writeUInt32LE(0x06054b50, 0);
  eocd.writeUInt16LE(0, 4);
  eocd.writeUInt16LE(0, 6);
  eocd.writeUInt16LE(entries.length, 8);
  eocd.writeUInt16LE(entries.length, 10);
  eocd.writeUInt32LE(centralDirBuf.length, 12);
  eocd.writeUInt32LE(offset, 16);
  eocd.writeUInt16LE(0, 20);

  return Buffer.concat([...localParts, centralDirBuf, eocd]);
}

const BINARY_EXTENSIONS = new Set(['.keystore', '.jks', '.p12', '.pfx', '.png', '.webp', '.jpg', '.jpeg', '.jar', '.aar']);
const BLOCKED_DIRS = new Set(['build', '.gradle', '.git', '.idea', 'node_modules']);
const BLOCKED_FILENAMES = new Set(['google-services.json', 'local.properties', '.ds_store']);
const BLOCKED_EXTENSIONS = new Set(['.keystore', '.jks', '.p12', '.pfx', '.pem', '.key']);

function isBlockedFile(name: string): boolean {
  const lower = name.toLowerCase();
  if (BLOCKED_FILENAMES.has(lower)) return true;
  if (lower.startsWith('.env')) return true;
  return BLOCKED_EXTENSIONS.has(path.extname(lower));
}

function isContainedRealPath(realRoot: string, targetPath: string): string | null {
  try {
    const realTarget = fs.realpathSync(targetPath);
    const rel = path.relative(realRoot, realTarget);
    if (rel === '' || (!rel.startsWith('..') && !path.isAbsolute(rel))) {
      return realTarget;
    }
    return null;
  } catch {
    return null;
  }
}

export function collectProjectFiles(rootDir: string): { path: string; content: string }[] {
  const results: { path: string; content: string }[] = [];
  if (!fs.existsSync(rootDir)) return results;
  const realRoot = fs.realpathSync(rootDir);

  function walk(dir: string) {
    const items = fs.readdirSync(dir, { withFileTypes: true });
    items.sort((a, b) => a.name.localeCompare(b.name));
    for (const item of items) {
      if (item.isSymbolicLink()) continue;
      const fullPath = path.join(dir, item.name);
      const realFull = isContainedRealPath(realRoot, fullPath);
      if (!realFull) continue;

      if (item.isDirectory()) {
        if (BLOCKED_DIRS.has(item.name.toLowerCase())) continue;
        walk(realFull);
      } else if (item.isFile()) {
        if (isBlockedFile(item.name)) continue;
        const rel = path.relative(realRoot, realFull).replace(/\\/g, '/');
        const ext = path.extname(item.name).toLowerCase();
        if (BINARY_EXTENSIONS.has(ext)) {
          results.push({
            path: rel,
            content: `[binary file: ${fs.statSync(realFull).size} bytes]`,
          });
        } else {
          results.push({
            path: rel,
            content: fs.readFileSync(realFull, 'utf8'),
          });
        }
      }
    }
  }

  walk(realRoot);
  return results;
}

export function collectProjectZipEntries(rootDir: string, rootPrefix = 'S3XY-Drive-Android'): ZipEntryInput[] {
  const results: ZipEntryInput[] = [];
  if (!fs.existsSync(rootDir)) return results;
  const realRoot = fs.realpathSync(rootDir);
  const safePrefix = sanitizeZipPath(rootPrefix);

  function walk(dir: string) {
    const items = fs.readdirSync(dir, { withFileTypes: true });
    items.sort((a, b) => a.name.localeCompare(b.name));
    for (const item of items) {
      if (item.isSymbolicLink()) continue;
      const fullPath = path.join(dir, item.name);
      const realFull = isContainedRealPath(realRoot, fullPath);
      if (!realFull) continue;

      if (item.isDirectory()) {
        if (BLOCKED_DIRS.has(item.name.toLowerCase())) continue;
        walk(realFull);
      } else if (item.isFile()) {
        if (isBlockedFile(item.name)) continue;
        const rel = path.relative(realRoot, realFull).replace(/\\/g, '/');
        results.push({
          relativePath: sanitizeZipPath(`${safePrefix}/${rel}`),
          content: fs.readFileSync(realFull),
          executable: item.name === 'gradlew' || item.name.endsWith('.sh'),
        });
      }
    }
  }

  walk(realRoot);
  return results;
}
