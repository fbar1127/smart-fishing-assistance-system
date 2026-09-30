"""
IsdaYou — download photos of CAUGHT (dead) fish from iNaturalist for the 14 Cebu classes.

Why: most online fish photos are underwater, but fishers photograph landed fish. iNaturalist
observers tag photos "Alive or Dead"; fish tagged Dead are nearly always market, boat or
in-hand photos — the same kind of photo as our Laguna dataset and as real app use.

Only research-grade observations (identity confirmed by the community) and only photos under
CC0, CC BY or CC BY-NC are downloaded. Every photo is logged in <out>/sources.csv.
Uses the same folders and sources.csv as gbif_download.py, so run this FIRST, then
gbif_download.py to top up classes that are still short.

Colab:
    !pip -q install requests pillow
    !python inat_download.py --out /content/drive/MyDrive/IsdaYou/Cebu_raw --per-class 400

Options:
    --per-class N     target images per class (counts images already in the folder)
    --only NAME ...   only these classes
    --any-state       also accept photos not tagged Dead (not recommended)
"""
import argparse
import csv
import hashlib
import io
import os
import sys
import time

import requests
from PIL import Image

API = "https://api.inaturalist.org/v1"
HEADERS = {"User-Agent": "IsdaYou-student-project/1.0 (BSCS 3A, educational use)"}
LICENSES = "cc0,cc-by,cc-by-nc"
ALIVE_OR_DEAD, DEAD = 17, 19          # iNaturalist controlled term "Alive or Dead" = "Dead"

# Same classes as gbif_download.py (PSA 2025 Marine Municipal Fisheries, Cebu)
CLASSES = {
    "Anchovies":        ["Stolephorus"],
    "Siganid":          ["Siganus"],
    "Sardines":         ["Sardinella"],
    "Mackerel":         ["Rastrelliger"],
    "Big-eyed Scad":    ["Selar crumenophthalmus"],
    "Threadfin Bream":  ["Nemipterus"],
    "Small Tuna":       ["Euthynnus affinis", "Auxis"],
    "Snapper":          ["Lutjanus"],
    "Goatfish":         ["Mullidae"],
    "Roundscad":        ["Decapterus"],
    "Flying Fish":      ["Exocoetidae"],
    "Parrotfish":       ["Scarus", "Chlorurus", "Hipposcarus"],   # iNaturalist files parrotfishes under Labridae, not "Scaridae"
    "Grouper":          ["Epinephelus"],
    "Cavalla":          ["Caranx"],
}


def get(url, **params):
    for attempt in range(5):
        try:
            r = requests.get(url, params=params, headers=HEADERS, timeout=30)
            if r.status_code == 200:
                return r
            if r.status_code in (429, 500, 502, 503):
                time.sleep(10 * (attempt + 1))      # iNaturalist asks for ~1 request per second
                continue
            return None
        except requests.RequestException:
            time.sleep(5 * (attempt + 1))
    return None


def taxon_id(name):
    r = get(f"{API}/taxa", q=name, is_active="true", per_page=10)
    if not r:
        return None, None
    for t in r.json().get("results", []):
        # exact scientific name, and must be a ray-finned fish (Actinopterygii, taxon 47178)
        fish = 47178 in (t.get("ancestor_ids") or []) or t.get("iconic_taxon_name") == "Actinopterygii"
        if t.get("name", "").lower() == name.lower() and fish:
            return t["id"], t.get("rank")
    return None, None


def observations(tid, dead_only=True):
    page = 1
    while True:
        params = {"taxon_id": tid, "quality_grade": "research", "photos": "true",
                  "photo_license": LICENSES, "per_page": 200, "page": page, "order_by": "votes"}
        if dead_only:
            params.update(term_id=ALIVE_OR_DEAD, term_value_id=DEAD)
        r = get(f"{API}/observations", **params)
        time.sleep(1.1)
        if not r:
            return
        res = r.json().get("results", [])
        if not res:
            return
        for o in res:
            yield o
        if page * 200 >= r.json().get("total_results", 0) or page >= 50:
            return
        page += 1


def save(url, path):
    r = get(url)
    if not r:
        return False
    try:
        im = Image.open(io.BytesIO(r.content)).convert("RGB")
    except Exception:
        return False
    if min(im.size) < 200:
        return False
    im.save(path, "JPEG", quality=90)
    return True


def load_seen(src_path):
    """URLs of every image downloaded before, including ones the team deleted,
    so a re-run never downloads a rejected image again."""
    seen = set()
    if os.path.exists(src_path):
        with open(src_path, newline="", encoding="utf-8") as fh:
            for row in csv.DictReader(fh):
                seen.add(row.get("image_url", ""))
    return seen


def write_kept(out, src_path):
    """sources_kept.csv = sources.csv without the images the team deleted (use this in the manuscript)."""
    if not os.path.exists(src_path):
        return 0
    with open(src_path, newline="", encoding="utf-8") as fh:
        rows = list(csv.DictReader(fh))
    kept = [r for r in rows if os.path.exists(os.path.join(out, r["class"], r["file"]))]
    if rows:
        with open(os.path.join(out, "sources_kept.csv"), "w", newline="", encoding="utf-8") as fh:
            wr = csv.DictWriter(fh, fieldnames=list(rows[0].keys()))
            wr.writeheader()
            wr.writerows(kept)
    return len(kept)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--out", required=True)
    ap.add_argument("--per-class", type=int, default=400)
    ap.add_argument("--only", nargs="*")
    ap.add_argument("--any-state", action="store_true")
    a = ap.parse_args()

    os.makedirs(a.out, exist_ok=True)
    src_path = os.path.join(a.out, "sources.csv")
    new = not os.path.exists(src_path)
    done = load_seen(src_path)
    f = open(src_path, "a", newline="", encoding="utf-8")
    w = csv.writer(f)
    if new:
        w.writerow(["class", "file", "scientific_name", "gbif_occurrence", "image_url", "license",
                    "creator", "rights_holder", "country", "basis_of_record", "dataset"])

    summary = []
    for cls, names in CLASSES.items():
        if a.only and cls not in a.only:
            continue
        folder = os.path.join(a.out, cls)
        os.makedirs(folder, exist_ok=True)
        have = len([x for x in os.listdir(folder) if x.lower().endswith(".jpg")])
        added = 0
        print(f"\n== {cls}: {have} already, target {a.per_class}")
        for n in names:
            tid, rank = taxon_id(n)
            print(f"   {n}: iNaturalist taxon {tid} ({rank})")
            if not tid:
                continue
            for o in observations(tid, dead_only=not a.any_state):
                if have >= a.per_class:
                    break
                photos = o.get("photos") or []
                if not photos:
                    continue
                p = photos[0]                       # first photo = the main one
                lic = (p.get("license_code") or "").lower()
                if lic not in LICENSES.split(","):
                    continue
                url = (p.get("url") or "").replace("square", "large")
                name = f"inat{o['id']}_{hashlib.md5(url.encode()).hexdigest()[:8]}.jpg"
                path = os.path.join(folder, name)
                if not url or url in done or os.path.exists(path):
                    continue
                if save(url, path):
                    have += 1
                    added += 1
                    w.writerow([cls, name, (o.get("taxon") or {}).get("name", ""),
                                f"https://www.inaturalist.org/observations/{o['id']}", url, lic,
                                p.get("attribution", ""), (o.get("user") or {}).get("login", ""),
                                o.get("place_guess", ""), "HUMAN_OBSERVATION (dead)" if not a.any_state else "HUMAN_OBSERVATION",
                                "iNaturalist research-grade"])
                    f.flush()
                    if added % 25 == 0:
                        print(f"   {cls}: {have}")
                time.sleep(0.3)
        summary.append((cls, have, added))
        print(f"   {cls}: {have} images ({added} new from iNaturalist)")
    f.close()
    write_kept(a.out, src_path)
    print("\nSUMMARY  (class, total in folder, new from iNaturalist)")
    for s in summary:
        print(f"  {s[0]:18} {s[1]:5} {s[2]:5}")


if __name__ == "__main__":
    sys.exit(main())
