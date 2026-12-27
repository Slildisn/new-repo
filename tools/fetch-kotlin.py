#!/usr/bin/env python3
"""Download the Kotlin 1.9.24 compiler jars used by tools/build-local.sh.

Only the jars needed to *run* the standalone Kotlin/JVM compiler are fetched:
the compiler itself plus its runtime dependencies (stdlib, script-runtime,
reflect, trove4j, annotations).  The compiler jar is large (~59 MiB), so it is
fetched in parallel byte ranges and resumed from a `.part` file when possible.

Pure standard-library Python 3; no curl/wget required.
"""

import argparse
import os
import sys
import time
import urllib.request
import zipfile

ARTIFACTS = [
    ("org/jetbrains/kotlin/kotlin-compiler/1.9.24/kotlin-compiler-1.9.24.jar",
     "kotlin-compiler-1.9.24.jar", True),
    ("org/jetbrains/kotlin/kotlin-stdlib/1.9.24/kotlin-stdlib-1.9.24.jar",
     "kotlin-stdlib-1.9.24.jar", False),
    ("org/jetbrains/kotlin/kotlin-script-runtime/1.9.24/kotlin-script-runtime-1.9.24.jar",
     "kotlin-script-runtime-1.9.24.jar", False),
    ("org/jetbrains/kotlin/kotlin-reflect/1.9.24/kotlin-reflect-1.9.24.jar",
     "kotlin-reflect-1.9.24.jar", False),
    ("org/jetbrains/intellij/deps/trove4j/1.0.20200330/trove4j-1.0.20200330.jar",
     "trove4j-1.0.20200330.jar", False),
    ("org/jetbrains/annotations/13.0/annotations-13.0.jar",
     "annotations-13.0.jar", False),
]

# Maven Central first (usually fastest); Aliyun as a fallback.
BASES = [
    "https://repo1.maven.org/maven2",
    "https://maven.aliyun.com/repository/public",
]
USER_AGENT = "ember3-build/1.0"
CHUNK = 6 * 1024 * 1024
WORKERS = 6


def log(msg):
    print(f"[kotlin] {msg}", flush=True)


def valid_zip(path):
    try:
        with zipfile.ZipFile(path) as zf:
            return zf.testzip() is None
    except Exception:
        return False


def fetch_all(urls, timeout=90):
    """GET a small file, trying each URL in turn. Returns bytes."""
    last = None
    for attempt in range(8):
        base = BASES[attempt % len(BASES)]
        url = base + "/" + urls
        try:
            req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
            with urllib.request.urlopen(req, timeout=timeout) as r:
                return r.read()
        except Exception as e:  # noqa: BLE001 - report and retry any network error
            last = f"{base}: {type(e).__name__}: {e}"
            log(f"GET {os.path.basename(urls)} attempt {attempt + 1} failed ({last})")
            time.sleep(1.5)
    raise RuntimeError(f"download failed: {urls} ({last})")


def head_size(rel):
    url = BASES[0] + "/" + rel
    req = urllib.request.Request(url, method="HEAD", headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(req, timeout=25) as r:
        return int(r.headers["Content-Length"])


def fetch_chunk(rel, start, end, part, idx):
    """Fetch one byte range of the compiler jar, retrying across mirrors."""
    for attempt in range(10):
        base = BASES[(idx + attempt) % len(BASES)]
        url = base + "/" + rel
        try:
            req = urllib.request.Request(url, headers={
                "User-Agent": USER_AGENT,
                "Range": f"bytes={start}-{end - 1}",
            })
            with urllib.request.urlopen(req, timeout=90) as r:
                if r.status != 206:
                    raise RuntimeError(f"HTTP {r.status}, expected 206")
                data = r.read()
            if len(data) != end - start:
                raise RuntimeError(f"short read {len(data)}/{end - start}")
            with open(part, "r+b") as fh:
                fh.seek(start)
                fh.write(data)
            return True
        except Exception as e:  # noqa: BLE001
            log(f"chunk {idx:02d} attempt {attempt + 1} via {base.split('/')[2]} failed: "
                f"{type(e).__name__}: {e}")
            time.sleep(1.5)
    return False


def download_big(rel, filename, dest):
    out = os.path.join(dest, filename)
    part = out + ".part"
    if os.path.isfile(out) and valid_zip(out):
        log(f"{filename} already valid ({os.path.getsize(out):,} bytes)")
        return True
    if os.path.isfile(out):
        log(f"removing invalid {filename}")
        os.remove(out)
    total = head_size(rel)
    have = os.path.getsize(part) if os.path.isfile(part) else 0
    if have > total:
        have = 0
    log(f"{filename}: {total:,} bytes remote, resuming at {have:,}")
    if not os.path.isfile(part) or have == 0:
        with open(part, "wb") as fh:
            fh.truncate(0)
    with open(part, "r+b") as fh:
        fh.truncate(total)
    ranges = []
    start = have
    idx = 0
    while start < total:
        end = min(total, start + CHUNK)
        ranges.append((start, end, idx))
        start = end
        idx += 1
    log(f"fetching {len(ranges)} chunks with {WORKERS} workers")
    from concurrent.futures import ThreadPoolExecutor, as_completed
    t0 = time.time()
    ok = True
    with ThreadPoolExecutor(max_workers=WORKERS) as ex:
        futures = [ex.submit(fetch_chunk, rel, s, e, part, i) for (s, e, i) in ranges]
        for fut in as_completed(futures):
            if not fut.result():
                ok = False
    if not ok:
        log(f"{filename}: chunk download failed; rerun to resume")
        return False
    log(f"fetched in {time.time() - t0:.1f}s; validating zip...")
    if not valid_zip(part):
        log(f"{filename}: zip validation failed; deleting .part")
        os.remove(part)
        return False
    os.replace(part, out)
    log(f"{filename} OK ({os.path.getsize(out):,} bytes)")
    return True


def main():
    ap = argparse.ArgumentParser(description=__doc__,
                                 formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--dest", default="/root/kotlin", help="directory for the Kotlin jars")
    args = ap.parse_args()
    dest = args.dest
    os.makedirs(dest, exist_ok=True)

    ok = True
    for rel, filename, big in ARTIFACTS:
        out = os.path.join(dest, filename)
        try:
            if big:
                good = download_big(rel, filename, dest)
            elif os.path.isfile(out) and valid_zip(out):
                log(f"{filename} already valid ({os.path.getsize(out):,} bytes)")
                good = True
            else:
                if os.path.isfile(out):
                    os.remove(out)
                data = fetch_all(rel)
                tmp = out + ".part"
                with open(tmp, "wb") as fh:
                    fh.write(data)
                if not valid_zip(tmp):
                    os.remove(tmp)
                    raise RuntimeError("zip validation failed")
                os.replace(tmp, out)
                log(f"{filename} OK ({os.path.getsize(out):,} bytes)")
                good = True
        except Exception as e:  # noqa: BLE001
            log(f"{filename}: FAILED: {type(e).__name__}: {e}")
            good = False
        ok = ok and good
        if not good:
            break

    if not ok:
        log("Kotlin jars are incomplete")
        return 1
    missing = [f for _, f, _ in ARTIFACTS if not valid_zip(os.path.join(dest, f))]
    if missing:
        log(f"invalid jars: {missing}")
        return 1
    log("all Kotlin jars present and valid")
    return 0


if __name__ == "__main__":
    sys.exit(main())
