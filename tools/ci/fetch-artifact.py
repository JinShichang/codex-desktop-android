#!/usr/bin/env python3
"""Download a workflow artifact with resume and integrity checks.

``gh run download`` streams the artifact through a zip layer and aborts the whole
transfer on a short TCP hiccup, which is painful for a 60 MB APK over a mobile
link. This fetch uses HTTP range requests to resume, retries with backoff, and
verifies the resulting zip before extracting only what is needed.
"""
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import subprocess
import sys
import time
import urllib.error
import urllib.request
import zipfile

API = "https://api.github.com"


def gh_token() -> str:
    result = subprocess.run(["gh", "auth", "token"], stdout=subprocess.PIPE,
                            stderr=subprocess.DEVNULL, text=True)
    token = result.stdout.strip()
    if not token:
        raise SystemExit("gh is not authenticated")
    return token


def request(url: str, token: str, *, method="GET", extra=None):
    headers = {"Authorization": f"Bearer {token}", "Accept": "application/vnd.github+json",
               "User-Agent": "codex-artifact-fetch"}
    if extra:
        headers.update(extra)
    return urllib.request.Request(url, headers=headers, method=method)


def artifact_url(repository: str, run_id: str, name: str, token: str) -> str:
    with urllib.request.urlopen(request(f"{API}/repos/{repository}/actions/runs/{run_id}/artifacts", token),
                                timeout=60) as response:
        payload = json.load(response)
    for item in payload.get("artifacts", []):
        if item["name"] == name:
            if item.get("expired"):
                raise SystemExit("artifact has expired")
            return item["archive_download_url"]
    raise SystemExit("artifact not found: " + name)


def download(url: str, destination: Path, token: str, attempts: int = 12) -> None:
    destination.parent.mkdir(parents=True, exist_ok=True)
    for attempt in range(1, attempts + 1):
        have = destination.stat().st_size if destination.exists() else 0
        extra = {"Authorization": f"Bearer {token}"}
        if have:
            extra["Range"] = f"bytes={have}-"
        try:
            with urllib.request.urlopen(request(url, token, extra=extra), timeout=120) as response:
                mode = "ab" if have and response.status == 206 else "wb"
                if mode == "wb":
                    have = 0
                total = response.headers.get("Content-Length")
                total = int(total) + have if total else None
                with destination.open(mode) as stream:
                    while True:
                        chunk = response.read(1 << 20)
                        if not chunk:
                            break
                        stream.write(chunk)
                        have += len(chunk)
                        if total:
                            print(f"\r{have}/{total} bytes", end="", flush=True)
            print()
            if zipfile.is_zipfile(destination):
                print("zip verified:", destination.stat().st_size, "bytes")
                return
            raise SystemExit("downloaded file is not a valid zip")
        except (urllib.error.URLError, TimeoutError, OSError) as error:
            print(f"\nattempt {attempt} interrupted: {error}", flush=True)
            time.sleep(min(5 * attempt, 30))
    raise SystemExit("download failed after retries")


def extract(archive: Path, wanted: str, output: Path) -> Path:
    output.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(archive) as zipped:
        for name in zipped.namelist():
            if name == wanted:
                target = output / wanted
                with zipped.open(name) as source, target.open("wb") as sink:
                    while True:
                        chunk = source.read(1 << 20)
                        if not chunk:
                            break
                        sink.write(chunk)
                print("extracted:", target, target.stat().st_size, "bytes")
                return target
    raise SystemExit("artifact does not contain " + wanted)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repository", required=True)
    parser.add_argument("--run-id", required=True)
    parser.add_argument("--artifact", required=True)
    parser.add_argument("--member", required=True)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--archive", type=Path)
    args = parser.parse_args()
    token = gh_token()
    archive = args.archive or (args.output.parent / (args.artifact + ".zip"))
    if not (archive.exists() and zipfile.is_zipfile(archive)):
        url = artifact_url(args.repository, args.run_id, args.artifact, token)
        download(url, archive, token)
    extract(archive, args.member, args.output)


if __name__ == "__main__":
    main()
