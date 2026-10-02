"""
IsdaYou — download MORE photos for classes that are still short, into a SEPARATE staging folder
for the team to check by hand.

    Cebu_raw/<Class>/      your checked photos (read only here: used to count what is missing)
    Cebu_more/<Class>/     NEW photos land here -> team checks them -> good ones go to Cebu_raw/<Class>/

What it never downloads again:
  * any photo already in Cebu_raw/sources.csv (kept, rejected or deleted by the team),
  * the same iNaturalist photo republished by GBIF under another web address,
  * any photo that looks the same as one already anywhere under Cebu_raw/ (image fingerprint).

Sources, in this order, until the class has enough NEW photos:
  1. iNaturalist research grade, photos tagged Dead first, then any photo
  2. GBIF records that do NOT come from iNaturalist (museums, other observation sites; PH first)
  3. iNaturalist "needs ID" observations (not yet confirmed -> check the species extra carefully)
  4. Wikimedia Commons
Licences: CC0 / public domain, CC BY, CC BY-NC (same rule as before). --allow-sa also accepts
CC BY-SA and CC BY-NC-SA (more photos, but the team must agree and list it in the manuscript).
Every new photo is added to Cebu_raw/sources.csv, so the sources_kept.csv rebuild cell still works.

How many: a class needs (target - photos in Cebu_raw/<Class>). Because only about 1 in 3-4
downloaded photos survives filtering + the human check, it downloads need x --factor photos.

Colab:
    !pip -q install requests pillow
    !python more_photos.py --raw /content/drive/MyDrive/IsdaYou/Cebu_raw --out /content/drive/MyDrive/IsdaYou/Cebu_more

Then: filter_images.py --root .../Cebu_more   (and optionally final_check.py --root .../Cebu_more)

Options:
    --target 150        photos wanted per class in Cebu_raw
    --factor 4          download need x factor photos
    --only NAME ...     only these classes
    --sources ...       any of: inat gbif needsid commons   (default: all four)
    --allow-sa          also accept share-alike licences
    --extra-photos      also take the 2nd/3rd photo of an iNaturalist observation (same fish ->
                        file names share the inat<observation id> prefix; keep them in ONE split)
"""
import argparse
import csv
import hashlib
import html
import io
import os
import re
import sys
import time
from collections import defaultdict

import numpy as np
import requests
from PIL import Image, ImageOps

INAT = "https://api.inaturalist.org/v1"
GBIF = "https://api.gbif.org/v1"
COMMONS = "https://commons.wikimedia.org/w/api.php"
HEADERS = {"User-Agent": "IsdaYou-student-project/1.0 (BSCS 3A, educational use)"}
INAT_DATASET = "50c9509d-22c7-4a22-a47d-8c48425ef4a7"      # GBIF dataset "iNaturalist research-grade"
ALIVE_OR_DEAD, DEAD = 17, 19
EXTS = (".jpg", ".jpeg", ".png")

# Same classes as before, plus a few close relatives sold under the same local name.
CLASSES = {
    "Anchovies":       ["Stolephorus", "Encrasicholina"],                     # dilis / bolinao
    "Siganid":         ["Siganus"],
    "Sardines":        ["Sardinella"],
    "Mackerel":        ["Rastrelliger kanagurta", "Rastrelliger brachysoma", "Rastrelliger faughni"],
    "Big-eyed Scad":   ["Selar crumenophthalmus"],
    "Threadfin Bream": ["Nemipterus"],
    "Small Tuna":      ["Euthynnus affinis", "Auxis thazard", "Auxis rochei"],
    "Snapper":         ["Lutjanus"],
    "Goatfish":        ["Mullidae"],
    "Roundscad":       ["Decapterus"],
    "Flying Fish":     ["Exocoetidae"],
    "Parrotfish":      ["Scarus", "Chlorurus", "Hipposcarus", "Calotomus", "Cetoscarus"],
    "Grouper":         ["Epinephelus"],
    "Cavalla":         ["Caranx"],
}
GBIF_RANKS = {"Mullidae": "FAMILY", "Exocoetidae": "FAMILY"}


# ---------------------------------------------------------------- helpers
def get(url, **params):
    for attempt in range(5):
        try:
            r = requests.get(url, params=params, headers=HEADERS, timeout=40)
            if r.status_code == 200:
                return r
            if r.status_code in (429, 500, 502, 503, 504):
                time.sleep(10 * (attempt + 1))
                continue
            return None
        except requests.RequestException:
            time.sleep(5 * (attempt + 1))
    return None


def key(url):
    """One key per real photo: iNat photo id when the URL is an iNaturalist photo (also via GBIF)."""
    m = re.search(r"/photos/(\d+)/", url or "")
    if m and "inaturalist" in url:
        return "inatphoto:" + m.group(1)
    return (url or "").split("?")[0]


def dhash(im, size=8):
    im = im.convert("L").resize((size + 1, size), Image.LANCZOS)
    a = np.asarray(im, dtype=np.int16)
    bits = (a[:, 1:] > a[:, :-1]).flatten()
    return np.uint64(int("".join("1" if b else "0" for b in bits), 2))


class Fingerprints:
    """Image fingerprints of everything we already have, to refuse look-alike re-downloads."""
    def __init__(self, max_dist=6):
        self.h = np.zeros(0, dtype=np.uint64)
        self.max_dist = max_dist

    def add(self, h):
        self.h = np.append(self.h, np.uint64(h))

    def seen(self, h):
        if not len(self.h):
            return False
        x = np.bitwise_xor(self.h, np.uint64(h))
        d = np.unpackbits(x.view(np.uint8).reshape(-1, 8), axis=1).sum(axis=1)
        return bool((d <= self.max_dist).any())


def scan_existing(root, fp, label):
    n = 0
    for d, _, files in os.walk(root):
        for f in files:
            if f.lower().endswith(EXTS):
                try:
                    with Image.open(os.path.join(d, f)) as im:
                        fp.add(dhash(ImageOps.exif_transpose(im)))
                    n += 1
                    if n % 500 == 0:
                        print(f"   fingerprinted {n} photos in {label} ...")
                except Exception:
                    pass
    print(f"   {n} photos fingerprinted in {label}")


def download(url):
    r = get(url)
    if not r:
        return None
    try:
        im = ImageOps.exif_transpose(Image.open(io.BytesIO(r.content))).convert("RGB")
    except Exception:
        return None
    if min(im.size) < 200:
        return None
    if max(im.size) > 1600:
        im.thumbnail((1600, 1600))
    return im


# ---------------------------------------------------------------- iNaturalist
def inat_taxon(name):
    r = get(f"{INAT}/taxa", q=name, is_active="true", per_page=10)
    if not r:
        return None
    for t in r.json().get("results", []):
        fish = 47178 in (t.get("ancestor_ids") or []) or t.get("iconic_taxon_name") == "Actinopterygii"
        if t.get("name", "").lower() == name.lower() and fish:
            return t["id"]
    return None


def inat_candidates(names, quality, dead_only, licences, extra):
    for n in names:
        tid = inat_taxon(n)
        print(f"     iNat {quality}{' dead' if dead_only else ''}: {n} -> taxon {tid}")
        if not tid:
            continue
        page = 1
        while page <= 50:
            p = {"taxon_id": tid, "quality_grade": quality, "photos": "true", "photo_license": licences,
                 "per_page": 200, "page": page, "order_by": "votes"}
            if dead_only:
                p.update(term_id=ALIVE_OR_DEAD, term_value_id=DEAD)
            r = get(f"{INAT}/observations", **p)
            time.sleep(1.1)
            if not r:
                break
            res = r.json().get("results", [])
            for o in res:
                photos = (o.get("photos") or [])[: (3 if extra else 1)]
                for ph in photos:
                    lic = (ph.get("license_code") or "").lower()
                    if lic not in licences.split(","):
                        continue
                    url = (ph.get("url") or "").replace("square", "large")
                    yield {"url": url, "prefix": f"inat{o['id']}", "scientific_name": (o.get("taxon") or {}).get("name", ""),
                           "link": f"https://www.inaturalist.org/observations/{o['id']}", "license": lic,
                           "creator": ph.get("attribution", ""), "rights_holder": (o.get("user") or {}).get("login", ""),
                           "country": o.get("place_guess", ""),
                           "basis": "HUMAN_OBSERVATION" + (" (dead)" if dead_only else ""),
                           "dataset": f"iNaturalist {quality.replace('_', ' ')}"}
            if not res or page * 200 >= r.json().get("total_results", 0):
                break
            page += 1


# ---------------------------------------------------------------- GBIF (non-iNaturalist)
def gbif_license(media, rec, allow_sa):
    raw = (media.get("license") or rec.get("license") or "").lower().replace("_", "-")
    if "publicdomain" in raw or "cc0" in raw:
        return "CC0_1_0"
    if "-nd" in raw:
        return None
    sa = "-sa" in raw
    if sa and not allow_sa:
        return None
    if "by-nc" in raw:
        return "CC_BY_NC_SA_4_0" if sa else "CC_BY_NC_4_0"
    if "by-sa" in raw:
        return "CC_BY_SA_4_0"
    if "/by/" in raw or raw.startswith("cc-by-4") or raw == "cc-by":
        return "CC_BY_4_0"
    return None


def gbif_candidates(names, allow_sa):
    for n in names:
        p = {"name": n, "class": "Actinopterygii", "strict": "true",
             "rank": GBIF_RANKS.get(n, "SPECIES" if " " in n else "GENUS")}
        r = get(f"{GBIF}/species/match", **p)
        k = r.json().get("usageKey") if r and r.json().get("matchType") in ("EXACT", "FUZZY") else None
        print(f"     GBIF: {n} -> taxonKey {k}")
        if not k:
            continue
        for country in ("PH", None):
            offset = 0
            while offset < 20000:
                q = {"taxonKey": k, "mediaType": "StillImage", "limit": 300, "offset": offset}
                if country:
                    q["country"] = country
                r = get(f"{GBIF}/occurrence/search", **q)
                if not r:
                    break
                j = r.json()
                for rec in j.get("results", []):
                    if rec.get("datasetKey") == INAT_DATASET:
                        continue                                  # iNaturalist is handled directly
                    media = [m for m in rec.get("media", []) if m.get("type") == "StillImage" and m.get("identifier")]
                    if not media:
                        continue
                    m = media[0]
                    lic = gbif_license(m, rec, allow_sa)
                    if not lic:
                        continue
                    yield {"url": m["identifier"], "prefix": f"gbif{rec.get('key')}",
                           "scientific_name": rec.get("scientificName", ""),
                           "link": f"https://www.gbif.org/occurrence/{rec.get('key')}", "license": lic,
                           "creator": m.get("creator") or rec.get("recordedBy", ""),
                           "rights_holder": m.get("rightsHolder") or rec.get("rightsHolder", ""),
                           "country": rec.get("countryCode", ""), "basis": rec.get("basisOfRecord", ""),
                           "dataset": rec.get("datasetName") or rec.get("datasetKey", "")}
                if j.get("endOfRecords", True):
                    break
                offset += 300
                time.sleep(0.5)


# ---------------------------------------------------------------- Wikimedia Commons
def commons_license(short, allow_sa):
    s = (short or "").lower()
    if "cc0" in s or "public domain" in s or s.startswith("pd"):
        return "CC0/PD"
    t = s.replace("-", " ").split()                 # "cc by-sa 4.0" -> ["cc","by","sa","4.0"]
    if "by" not in t or "nd" in t:
        return None
    if "sa" in t and not allow_sa:
        return None
    return short


def commons_candidates(names, allow_sa):
    for n in names:
        print(f"     Commons: {n}")
        cont = {}
        for _ in range(20):
            p = {"action": "query", "format": "json", "generator": "search",
                 "gsrsearch": f'"{n}" filetype:bitmap', "gsrnamespace": 6, "gsrlimit": 50,
                 "prop": "imageinfo", "iiprop": "url|extmetadata|mime", "iiurlwidth": 1280}
            p.update(cont)
            r = get(COMMONS, **p)
            time.sleep(1.0)
            if not r:
                break
            j = r.json()
            for page in (j.get("query", {}).get("pages", {}) or {}).values():
                info = (page.get("imageinfo") or [{}])[0]
                if info.get("mime") not in ("image/jpeg", "image/png"):
                    continue
                meta = info.get("extmetadata", {})
                lic = commons_license(meta.get("LicenseShortName", {}).get("value"), allow_sa)
                if not lic:
                    continue
                artist = re.sub("<[^>]+>", "", html.unescape(meta.get("Artist", {}).get("value", ""))).strip()
                yield {"url": info.get("thumburl") or info.get("url"), "prefix": "commons",
                       "scientific_name": n, "link": info.get("descriptionurl", ""), "license": lic,
                       "creator": artist, "rights_holder": artist, "country": "",
                       "basis": "WIKIMEDIA_COMMONS", "dataset": "Wikimedia Commons"}
            if "continue" not in j:
                break
            cont = j["continue"]


# ---------------------------------------------------------------- main
def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--raw", required=True, help="Cebu_raw folder (checked photos + sources.csv)")
    ap.add_argument("--out", required=True, help="staging folder for new photos, e.g. Cebu_more")
    ap.add_argument("--target", type=int, default=150)
    ap.add_argument("--factor", type=float, default=4)
    ap.add_argument("--only", nargs="*")
    ap.add_argument("--sources", nargs="*", default=["inat", "gbif", "needsid", "commons"])
    ap.add_argument("--allow-sa", action="store_true")
    ap.add_argument("--extra-photos", action="store_true")
    a = ap.parse_args()

    licences = "cc0,cc-by,cc-by-nc" + (",cc-by-sa,cc-by-nc-sa" if a.allow_sa else "")
    src_path = os.path.join(a.raw, "sources.csv")
    seen = set()
    if os.path.exists(src_path):
        with open(src_path, newline="", encoding="utf-8") as fh:
            for row in csv.DictReader(fh):
                seen.add(key(row.get("image_url", "")))
    print(f"{len(seen)} photos already in sources.csv will be skipped")

    plan = {}
    for cls in CLASSES:
        if a.only and cls not in a.only:
            continue
        folder = os.path.join(a.raw, cls)
        have = len([f for f in os.listdir(folder) if f.lower().endswith(EXTS)]) if os.path.isdir(folder) else 0
        need = max(0, a.target - have)
        if need:
            plan[cls] = (have, need, int(need * a.factor))
    if not plan:
        print("Every class already has the target. Nothing to download.")
        return
    print("\nPlan (class, in Cebu_raw, missing, will download):")
    for c, (h, n, q) in plan.items():
        print(f"  {c:18} {h:5} {n:5} {q:5}")

    print("\nFingerprinting existing photos (so look-alikes are not downloaded again) ...")
    fp = Fingerprints()
    scan_existing(a.raw, fp, "Cebu_raw")
    if os.path.isdir(a.out):
        scan_existing(a.out, fp, "Cebu_more")

    new_file = not os.path.exists(src_path)
    fh = open(src_path, "a", newline="", encoding="utf-8")
    w = csv.writer(fh)
    if new_file:
        w.writerow(["class", "file", "scientific_name", "gbif_occurrence", "image_url", "license",
                    "creator", "rights_holder", "country", "basis_of_record", "dataset"])

    report = []
    for cls, (have, need, quota) in plan.items():
        names = CLASSES[cls]
        out = os.path.join(a.out, cls)
        os.makedirs(out, exist_ok=True)
        got = defaultdict(int)
        print(f"\n== {cls}: {have} in Cebu_raw, missing {need}, downloading up to {quota}")
        streams = []
        if "inat" in a.sources:
            streams += [("iNat", inat_candidates(names, "research", True, licences, a.extra_photos)),
                        ("iNat", inat_candidates(names, "research", False, licences, a.extra_photos))]
        if "gbif" in a.sources:
            streams.append(("GBIF", gbif_candidates(names, a.allow_sa)))
        if "needsid" in a.sources:
            streams.append(("iNat needs-ID", inat_candidates(names, "needs_id", False, licences, a.extra_photos)))
        if "commons" in a.sources:
            streams.append(("Commons", commons_candidates(names, a.allow_sa)))
        total = 0
        for label, stream in streams:
            if total >= quota:
                break
            for c in stream:
                if total >= quota:
                    break
                k = key(c["url"])
                if not c["url"] or k in seen:
                    continue
                seen.add(k)                         # never try the same photo twice
                im = download(c["url"])
                time.sleep(0.3)
                if im is None:
                    continue
                h = dhash(im)
                if fp.seen(h):
                    got["look-alike skipped"] += 1
                    continue
                fp.add(h)
                name = f"{c['prefix']}_{hashlib.md5(c['url'].encode()).hexdigest()[:8]}.jpg"
                im.save(os.path.join(out, name), "JPEG", quality=90)
                w.writerow([cls, name, c["scientific_name"], c["link"], c["url"], c["license"],
                            c["creator"], c["rights_holder"], c["country"], c["basis"], c["dataset"]])
                fh.flush()
                total += 1
                got[label] += 1
                if total % 25 == 0:
                    print(f"   {cls}: {total} new")
        print(f"   {cls}: {total} new  " + ", ".join(f"{k} {v}" for k, v in got.items()))
        report.append((cls, have, need, total, dict(got)))
    fh.close()

    print("\nSUMMARY  (class, in Cebu_raw, missing, NEW in Cebu_more)")
    for cls, have, need, total, got in report:
        warn = "  <- sources running out" if total < need * 1.5 else ""
        print(f"  {cls:18} {have:5} {need:5} {total:5}{warn}")
    print(f"\nNew photos are in {a.out}/<Class>/. Next: run filter_images.py --root {a.out}, check by hand,"
          f" then move the good ones to {a.raw}/<Class>/.")


if __name__ == "__main__":
    sys.exit(main())
