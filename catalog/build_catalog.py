#!/usr/bin/env python3
"""Build docs/catalog.json for the sva store.

For every app in catalog/sources.json:
  1. find its newest APK (a GitHub release asset, or a file committed in a repo),
  2. skip it if nothing changed since the last run,
  3. otherwise download it, read its package name, version and signing key,
  4. refuse it if the version went down, the key changed, or the package is wrong,
  5. copy it into a release of this (public) repo so testers can download it,
  6. write its entry into the catalog.

One broken app never removes the others: it keeps its previous entry and the run
ends with an error so the workflow shows red.

Environment:
  SOURCE_TOKEN       token that can read the (private) app repos
  GITHUB_TOKEN       token that can write releases in this repo
  GITHUB_REPOSITORY  this repo, e.g. bharath-hk/sva-app-store (set by Actions)

Local test without uploading:  python catalog/build_catalog.py --dry-run
"""

import argparse
import hashlib
import json
import os
import re
import shutil
import sys
import tempfile
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SOURCES = ROOT / "catalog" / "sources.json"
DOCS = ROOT / "docs"
CATALOG = DOCS / "catalog.json"
ICONS = DOCS / "icons"
API = "https://api.github.com"
UA = "sva-catalog"
MAX_CHANGELOG = 1500


class NotFound(Exception):
    pass


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


_no_redirect = urllib.request.build_opener(NoRedirect)


# --- GitHub helpers -----------------------------------------------------------

def gh(method, url, token, data=None, headers=None):
    if not url.startswith("http"):
        url = API + url
    h = {"Accept": "application/vnd.github+json", "X-GitHub-Api-Version": "2022-11-28", "User-Agent": UA}
    if token:
        h["Authorization"] = f"Bearer {token}"
    body = None
    if data is not None:
        if isinstance(data, (bytes, bytearray)):
            body = data
        else:
            body = json.dumps(data).encode()
            h["Content-Type"] = "application/json"
    if headers:
        h.update(headers)
    req = urllib.request.Request(url, data=body, headers=h, method=method)
    try:
        with urllib.request.urlopen(req, timeout=300) as resp:
            content = resp.read()
    except urllib.error.HTTPError as e:
        if e.code == 404:
            raise NotFound(f"{method} {url}: not found (or the token can't see it)") from None
        raise RuntimeError(f"{method} {url} -> HTTP {e.code}: {e.read()[:300].decode(errors='replace')}") from None
    return json.loads(content) if content else None


def download(url, dest, token=None, accept="application/octet-stream"):
    """Download to dest. GitHub answers private-asset requests with a redirect to signed
    storage, which must be fetched *without* the token, so redirects are followed by hand."""
    h = {"Accept": accept, "User-Agent": UA}
    if token:
        h["Authorization"] = f"Bearer {token}"
    try:
        resp = _no_redirect.open(urllib.request.Request(url, headers=h), timeout=300)
    except urllib.error.HTTPError as e:
        if e.code in (301, 302, 303, 307, 308) and e.headers.get("Location"):
            resp = urllib.request.urlopen(
                urllib.request.Request(e.headers["Location"], headers={"User-Agent": UA}), timeout=300)
        else:
            raise RuntimeError(f"download {url} -> HTTP {e.code}") from None
    with resp, open(dest, "wb") as f:
        shutil.copyfileobj(resp, f, 1 << 20)


# --- Sources ------------------------------------------------------------------

def resolve_github_release(src, token):
    repo, tag = src["repo"], src.get("tag", "latest")
    if tag == "latest":  # newest release that is not a draft or pre-release
        rel = gh("GET", f"/repos/{repo}/releases/latest", token)
    else:
        rel = gh("GET", f"/repos/{repo}/releases/tags/{urllib.parse.quote(tag)}", token)
    pattern = re.compile(src.get("asset", r"\.apk$"))
    assets = [a for a in rel["assets"] if pattern.search(a["name"])]
    if not assets:
        raise RuntimeError(f"release {rel['tag_name']} of {repo} has no asset matching {pattern.pattern}")
    asset = max(assets, key=lambda a: a["updated_at"])
    return {
        "sourceId": f"asset:{asset['id']}:{asset['updated_at']}",
        "url": asset["url"],
        "accept": "application/octet-stream",
        "notes": rel.get("body") or "",
        "released": rel.get("published_at") or asset["updated_at"],
        "label": f"{repo} release {rel['tag_name']} / {asset['name']}",
    }


def resolve_repo_file(src, token):
    repo, path, ref = src["repo"], src["path"], src.get("ref")
    query = f"?ref={urllib.parse.quote(ref)}" if ref else ""
    meta = gh("GET", f"/repos/{repo}/contents/{urllib.parse.quote(path)}{query}", token)
    params = {"path": path, "per_page": "1"}
    if ref:
        params["sha"] = ref
    commits = gh("GET", f"/repos/{repo}/commits?{urllib.parse.urlencode(params)}", token) or []
    commit = commits[0]["commit"] if commits else None
    return {
        "sourceId": f"file:{meta['sha']}",
        "url": f"{API}/repos/{repo}/contents/{urllib.parse.quote(path)}{query}",
        "accept": "application/vnd.github.raw",
        "notes": commit["message"] if commit else "",
        "released": commit["committer"]["date"] if commit else None,
        "label": f"{repo}:{path}",
    }


RESOLVERS = {"github-release": resolve_github_release, "repo-file": resolve_repo_file}


# --- APK inspection -------------------------------------------------------------

def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def inspect_apk(path):
    try:  # androguard logs a lot through loguru; keep the Actions log readable
        from loguru import logger
        logger.remove()
    except Exception:
        pass
    from androguard.core.apk import APK

    apk = APK(str(path))
    signers = set()
    for getter in ("get_certificates_der_v3", "get_certificates_der_v2"):
        try:
            signers.update(hashlib.sha256(der).hexdigest() for der in getattr(apk, getter)())
        except Exception:
            pass
    if not signers:  # v1 (JAR) signature only
        try:
            signers.update(hashlib.sha256(c.dump()).hexdigest() for c in apk.get_certificates_v1())
        except Exception:
            pass
    return {
        "apk": apk,
        "packageName": apk.get_package(),
        "versionCode": int(apk.get_androidversion_code()),
        "versionName": apk.get_androidversion_name() or "",
        "minSdk": int(apk.get_min_sdk_version() or 1),
        "label": apk.get_app_name() or "",
        "signers": sorted(signers),
    }


def save_icon(apk, app_id):
    """Best effort: copy the app's launcher PNG/WebP into docs/icons. Returns the file name or None."""
    candidates = []
    try:
        icon = apk.get_app_icon(max_dpi=65536)
        if icon:
            candidates.append(icon)
    except Exception:
        pass
    files = apk.get_files()
    for density in ("xxxhdpi", "xxhdpi", "xhdpi", "hdpi"):
        for name in ("ic_launcher", "ic_launcher_round"):
            candidates += [f for f in files if re.search(rf"res/mipmap-{density}[^/]*/{name}\.(png|webp)$", f)]
    for path in candidates:
        ext = path.rsplit(".", 1)[-1].lower()
        if ext not in ("png", "webp"):
            continue
        data = apk.get_file(path)
        if not data:
            continue
        ICONS.mkdir(parents=True, exist_ok=True)
        for old in ICONS.glob(f"{app_id}.*"):
            old.unlink()
        out = ICONS / f"{app_id}.{ext}"
        out.write_bytes(data)
        return out.name
    return None


# --- Mirror into this repo's releases ------------------------------------------

def mirror(app_id, apk_path, version_code, token, repo, keep):
    tag = f"apk-{app_id}"
    try:
        rel = gh("GET", f"/repos/{repo}/releases/tags/{tag}", token)
    except NotFound:
        rel = gh("POST", f"/repos/{repo}/releases", token, {
            "tag_name": tag,
            "name": f"{app_id} builds",
            "body": "APK copies for the sva store. Managed by the catalog workflow; don't edit by hand.",
            "make_latest": "false",
        })
    name = f"{app_id}-{version_code}.apk"
    for asset in rel["assets"]:
        if asset["name"] == name:
            gh("DELETE", f"/repos/{repo}/releases/assets/{asset['id']}", token)
    upload_url = rel["upload_url"].split("{")[0] + "?" + urllib.parse.urlencode({"name": name})
    uploaded = gh("POST", upload_url, token, data=Path(apk_path).read_bytes(),
                  headers={"Content-Type": "application/vnd.android.package-archive"})
    # Keep a few older builds so a tester who is mid-download isn't cut off.
    older = sorted((a for a in rel["assets"] if a["name"] != name and a["name"].endswith(".apk")),
                   key=lambda a: a["created_at"], reverse=True)
    for asset in older[max(keep - 1, 0):]:
        gh("DELETE", f"/repos/{repo}/releases/assets/{asset['id']}", token)
    return uploaded["browser_download_url"]


# --- Catalog entries -------------------------------------------------------------

def changelog(notes, mode):
    notes = (notes or "").strip()
    if mode == "none":
        return ""
    if mode == "first-line":
        notes = notes.splitlines()[0].strip() if notes else ""
    return notes[:MAX_CHANGELOG] + ("…" if len(notes) > MAX_CHANGELOG else "")


def build_entry(app, old, workdir, ctx):
    src = app["source"]
    if src["type"] not in RESOLVERS:
        raise RuntimeError(f"unknown source type {src['type']!r}")
    ref = RESOLVERS[src["type"]](src, ctx["source_token"])
    config_fields = {
        "id": app["id"],
        "summary": app.get("summary", ""),
    }

    if old and old.get("sourceId") == ref["sourceId"]:
        print(f"  unchanged: {ref['label']}")
        return {**old, **config_fields, "name": app.get("name") or old["name"]}

    print(f"  new build: {ref['label']}")
    apk_path = Path(workdir) / f"{app['id']}.apk"
    download(ref["url"], apk_path, ctx["source_token"], ref["accept"])
    info = inspect_apk(apk_path)
    sha = sha256_file(apk_path)

    expected_pkg = app.get("packageName") or (old or {}).get("packageName")
    if expected_pkg and info["packageName"] != expected_pkg:
        raise RuntimeError(f"APK is {info['packageName']}, expected {expected_pkg}")
    if not info["signers"]:
        raise RuntimeError("APK is not signed")
    pinned = app.get("signerSha256") or (old or {}).get("signerSha256")
    if pinned and not set(s.lower() for s in pinned) & set(info["signers"]):
        raise RuntimeError(
            "APK is signed with a different key than before. Testers could not update to it. "
            "If the key change is intended, set \"signerSha256\" for this app in sources.json "
            f"to {info['signers']} (testers must then uninstall and reinstall).")

    if old:
        if info["versionCode"] < old["versionCode"]:
            raise RuntimeError(f"versionCode went down ({old['versionCode']} -> {info['versionCode']})")
        if info["versionCode"] == old["versionCode"]:
            if sha == old["sha256"]:
                print("  same file as published; nothing to do")
                return {**old, **config_fields, "sourceId": ref["sourceId"],
                        "name": app.get("name") or old["name"]}
            raise RuntimeError(f"new APK has the same versionCode ({info['versionCode']}) as the "
                               "published one; phones would not see it as an update. Bump versionCode.")

    if ctx["dry_run"]:
        apk_url = f"(dry run) {ref['label']}"
    else:
        apk_url = mirror(app["id"], apk_path, info["versionCode"], ctx["publish_token"],
                         ctx["publish_repo"], ctx["keep"])

    icon_url = app.get("iconUrl")
    if not icon_url:
        icon_file = save_icon(info["apk"], app["id"])
        if icon_file:
            icon_url = f"{ctx['pages_url']}icons/{icon_file}?v={info['versionCode']}"
        elif old:
            icon_url = old.get("iconUrl")

    print(f"  {info['packageName']} {info['versionName']} (code {info['versionCode']})")
    return {
        **config_fields,
        "packageName": info["packageName"],
        "name": app.get("name") or info["label"] or app["id"],
        "versionCode": info["versionCode"],
        "versionName": info["versionName"],
        "apkUrl": apk_url,
        "sha256": sha,
        "signerSha256": info["signers"],
        "sizeBytes": apk_path.stat().st_size,
        "minSdk": info["minSdk"],
        "iconUrl": icon_url,
        "changelog": changelog(ref["notes"], app.get("changelog", "full")),
        "releasedAt": ref["released"],
        "sourceId": ref["sourceId"],
    }


def write_qr(url):
    try:
        import qrcode
        import qrcode.image.svg
    except ImportError:
        print("qrcode not installed; skipping qr.svg")
        return
    out = DOCS / "qr.svg"
    tmp = DOCS / "qr.svg.tmp"
    qrcode.make(url, image_factory=qrcode.image.svg.SvgPathImage, border=2).save(str(tmp))
    if out.exists() and out.read_bytes() == tmp.read_bytes():
        tmp.unlink()
    else:
        tmp.replace(out)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--dry-run", action="store_true", help="check every source but upload nothing")
    parser.add_argument("--only", help="build only this app id (others keep their entries)")
    args = parser.parse_args()

    cfg = json.loads(SOURCES.read_text(encoding="utf-8"))
    prev = json.loads(CATALOG.read_text(encoding="utf-8")) if CATALOG.exists() else {"apps": []}
    prev_by_id = {a["id"]: a for a in prev.get("apps", [])}
    pages_url = cfg["pagesUrl"].rstrip("/") + "/"
    ctx = {
        "source_token": os.environ.get("SOURCE_TOKEN") or os.environ.get("GITHUB_TOKEN"),
        "publish_token": os.environ.get("GITHUB_TOKEN"),
        "publish_repo": os.environ.get("GITHUB_REPOSITORY") or cfg["storeRepo"],
        "keep": int(cfg.get("keepBuilds", 3)),
        "pages_url": pages_url,
        "dry_run": args.dry_run,
    }
    if not args.dry_run and not ctx["publish_token"]:
        sys.exit("GITHUB_TOKEN is not set")

    ids = [a["id"] for a in cfg["apps"]]
    if len(ids) != len(set(ids)):
        sys.exit("sources.json: app ids must be unique")

    apps, errors = [], []
    with tempfile.TemporaryDirectory() as workdir:
        for app in cfg["apps"]:
            old = prev_by_id.get(app["id"])
            print(f"[{app['id']}]")
            if args.only and app["id"] != args.only:
                if old:
                    apps.append(old)
                continue
            try:
                apps.append(build_entry(app, old, workdir, ctx))
            except Exception as e:  # keep going; one broken app must not hide the others
                msg = f"{app['id']}: {e}"
                errors.append(msg)
                print(f"::error::{msg}")
                if old:
                    apps.append(old)

    if args.dry_run:
        print(json.dumps({"apps": [{k: v for k, v in a.items() if k != "changelog"} for a in apps]}, indent=2))
    elif apps != prev.get("apps") or cfg["storeName"] != prev.get("storeName"):
        catalog = {
            "schemaVersion": 1,
            "storeName": cfg["storeName"],
            "generatedAt": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
            "apps": apps,
        }
        DOCS.mkdir(exist_ok=True)
        CATALOG.write_text(json.dumps(catalog, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
        print("catalog.json updated")
    else:
        print("catalog.json unchanged")
    if not args.dry_run:
        write_qr(pages_url)

    if errors:
        print("\nProblems:\n  " + "\n  ".join(errors))
        sys.exit(1)


if __name__ == "__main__":
    main()
