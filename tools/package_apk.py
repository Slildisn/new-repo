#!/usr/bin/env python3
"""Repack aapt2 output + d8 dex files into an installable APK.

This is the local-build replacement for `zipalign` (which is only shipped as an
x86_64 binary in the SDK and cannot run on this aarch64 phone). It rewrites the
archive with the same alignment conventions zipalign uses:

  * `resources.arsc` is stored uncompressed and aligned on a 4-byte boundary
    (required when targetSdkVersion >= 30, i.e. Android 11+);
  * `classes*.dex` is stored uncompressed and aligned on a 4-byte boundary;
  * native libraries (`*.so`) are stored uncompressed and page aligned;
  * every other entry keeps the compression method aapt2 chose for it.

Alignment padding is appended to the local-header extra field as zero bytes,
exactly like AOSP zipalign's ZipEntry::addPadding().
"""

import argparse
import os
import struct
import sys
import time
import zipfile
import zlib

LOCAL_HEADER = struct.Struct("<IHHHHHIIIHH")
CENTRAL_HEADER = struct.Struct("<IHHHHHHIIIHHHHHII")
EOCD = struct.Struct("<IHHHHIIH")
ZIP_FLAG_UTF8 = 0x0800
ZIP_STORED = 0
ZIP_DEFLATED = 8


def dos_datetime(ts=None):
    t = time.localtime(ts if ts is not None else time.time())
    year = max(1980, min(2107, t.tm_year))
    dos_time = (t.tm_hour << 11) | (t.tm_min << 5) | (t.tm_sec // 2)
    dos_date = ((year - 1980) << 9) | (t.tm_mon << 5) | t.tm_mday
    return dos_time, dos_date


def raw_deflate(data):
    comp = zlib.compressobj(9, zlib.DEFLATED, -15)
    return comp.compress(data) + comp.flush()


class Entry:
    __slots__ = ("name", "method", "flags", "mtime", "mdate", "crc", "csize",
                 "usize", "data", "extra", "offset", "align", "_raw")

    def __init__(self, name, method, mtime, mdate, data, extra=b"", flags=None):
        self.name = name
        self.method = method
        self.flags = flags if flags is not None else (
            ZIP_FLAG_UTF8 if any(ord(c) > 127 for c in name) else 0)
        self.mtime = mtime
        self.mdate = mdate
        # `data` is always the uncompressed payload; `_raw` is what goes in the zip.
        self._raw = data if method == ZIP_STORED else raw_deflate(data)
        self.crc = zlib.crc32(data) & 0xFFFFFFFF
        self.usize = len(data)
        self.csize = len(self._raw)
        self.data = data
        self.extra = extra
        self.offset = 0
        self.align = None

    def payload(self):
        return self._raw


def read_base_entries(path):
    """Read every entry of the aapt2-produced APK as (name, method, time, date, raw bytes, extra)."""
    entries = []
    with zipfile.ZipFile(path) as zf:
        for info in zf.infolist():
            name = info.filename
            data = zf.read(info)  # uncompressed payload
            dt = info.date_time
            try:
                ts = time.mktime((dt[0], dt[1], dt[2], dt[3], dt[4], dt[5], 0, 0, -1))
            except (OverflowError, ValueError):
                ts = None
            mtime, mdate = dos_datetime(ts)
            entries.append({
                "name": name,
                "is_dir": name.endswith("/"),
                "method": info.compress_type,
                "mtime": mtime,
                "mdate": mdate,
                "data": data,
                "extra": info.extra or b"",
            })
    return entries


def target_method_for(name, original_method):
    """Return (method, alignment) for an entry."""
    if name == "resources.arsc":
        return ZIP_STORED, 4
    if name.endswith(".dex"):
        return ZIP_STORED, 4
    if name.endswith(".so"):
        return ZIP_STORED, 4096
    if original_method == ZIP_STORED:
        return ZIP_STORED, None
    return ZIP_DEFLATED, None


def align_extra(offset, name_len, existing_extra, align):
    """zipalign-style padding: append zero bytes to the extra field until the payload is aligned."""
    if not align or align <= 1:
        return existing_extra
    base = offset + LOCAL_HEADER.size + name_len + len(existing_extra)
    pad = (align - (base % align)) % align
    return existing_extra + b"\x00" * pad


def payload_offset(entry):
    return entry.offset + LOCAL_HEADER.size + len(entry.name.encode("utf-8")) + len(entry.extra)


def build_apk(base_path, dex_dir, out_path):
    raw_entries = read_base_entries(base_path)
    entries = []
    for item in raw_entries:
        name = item["name"]
        if item["is_dir"]:
            entries.append(Entry(name, ZIP_STORED, item["mtime"], item["mdate"], b"",
                                 extra=item["extra"]))
            continue
        method, align = target_method_for(name, item["method"])
        entry = Entry(name, method, item["mtime"], item["mdate"], item["data"],
                      extra=item["extra"])
        entry.align = align
        entries.append(entry)

    # Append dex files produced by d8 (classes.dex, classes2.dex, ...).
    dex_names = sorted(f for f in os.listdir(dex_dir) if f.endswith(".dex"))
    if not dex_names:
        raise SystemExit(f"no .dex files found in {dex_dir}")
    dex_order = []
    for f in dex_names:
        if f == "classes.dex":
            dex_order.append(f)
    for f in dex_names:
        if f != "classes.dex":
            dex_order.append(f)
    mtime, mdate = dos_datetime()
    for f in dex_order:
        with open(os.path.join(dex_dir, f), "rb") as fh:
            data = fh.read()
        e = Entry(f, ZIP_STORED, mtime, mdate, data, extra=b"")
        e.align = 4
        entries.append(e)

    # Layout + write.
    os.makedirs(os.path.dirname(os.path.abspath(out_path)), exist_ok=True)
    cd_records = []
    with open(out_path, "wb") as out:
        for e in entries:
            e.offset = out.tell()
            name_b = e.name.encode("utf-8")
            if e.method == ZIP_STORED and e.align:
                e.extra = align_extra(e.offset, len(name_b), e.extra, e.align)
            payload = e.payload()
            if len(payload) != e.csize:
                raise SystemExit(f"internal error: size mismatch for {e.name}")
            out.write(LOCAL_HEADER.pack(
                0x04034B50, 20, e.flags, e.method, e.mtime, e.mdate,
                e.crc, e.csize, e.usize, len(name_b), len(e.extra)))
            out.write(name_b)
            out.write(e.extra)
            out.write(payload)
            cd_records.append((e, name_b))

        cd_offset = out.tell()
        for e, name_b in cd_records:
            out.write(CENTRAL_HEADER.pack(
                0x02014B50, 20, 20, e.flags, e.method, e.mtime, e.mdate,
                e.crc, e.csize, e.usize, len(name_b), len(e.extra), 0, 0,
                0, 0, e.offset))
            out.write(name_b)
            out.write(e.extra)
        cd_size = out.tell() - cd_offset
        out.write(EOCD.pack(0x06054B50, 0, 0, len(entries), len(entries),
                            cd_size, cd_offset, 0))

    return entries


def validate(path, entries):
    ok = True
    with zipfile.ZipFile(path) as zf:
        bad = zf.testzip()
        if bad is not None:
            raise SystemExit(f"zip CRC check failed for {bad}")
        names = zf.namelist()
        if len(names) != len(entries):
            raise SystemExit(f"entry count mismatch: {len(names)} != {len(entries)}")
        print(f"  entries: {len(names)}")
        for info in zf.infolist():
            off = info.header_offset + LOCAL_HEADER.size + len(info.filename.encode("utf-8")) + len(info.extra)
            if info.filename == "resources.arsc":
                good = info.compress_type == ZIP_STORED and off % 4 == 0
                ok = ok and good
                print(f"  resources.arsc: stored={info.compress_type == ZIP_STORED} offset={off} align4={off % 4 == 0} {'OK' if good else 'BAD'}")
            elif info.filename.endswith(".dex"):
                good = info.compress_type == ZIP_STORED and off % 4 == 0
                ok = ok and good
                print(f"  {info.filename}: {info.file_size} bytes stored={info.compress_type == ZIP_STORED} offset={off} align4={off % 4 == 0} {'OK' if good else 'BAD'}")
            elif info.filename.endswith(".so"):
                good = info.compress_type == ZIP_STORED and off % 4096 == 0
                ok = ok and good
                print(f"  {info.filename}: stored={info.compress_type == ZIP_STORED} offset={off} page_align={off % 4096 == 0} {'OK' if good else 'BAD'}")
    return ok


def main():
    ap = argparse.ArgumentParser(description=__doc__,
                                 formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--base", required=True, help="aapt2 link output APK")
    ap.add_argument("--dex-dir", required=True, help="directory with classes*.dex from d8")
    ap.add_argument("--out", required=True, help="unsigned APK to write")
    args = ap.parse_args()

    if not os.path.isfile(args.base):
        raise SystemExit(f"base APK not found: {args.base}")
    if not os.path.isdir(args.dex_dir):
        raise SystemExit(f"dex dir not found: {args.dex_dir}")

    entries = build_apk(args.base, args.dex_dir, args.out)
    print(f"packaged {args.out} ({os.path.getsize(args.out):,} bytes)")
    if not validate(args.out, entries):
        raise SystemExit("alignment validation FAILED")
    print("alignment: OK")


if __name__ == "__main__":
    main()
