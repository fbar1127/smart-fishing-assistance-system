"""
IsdaYou — download licensed fish images from GBIF for the 14 Cebu classes.

GBIF (gbif.org) collects biodiversity records from museums, researchers and iNaturalist.
Only images whose licence allows reuse are downloaded: CC0, CC BY and CC BY-NC.
Every image is recorded in <out>/sources.csv (licence, author, link) for the manuscript.

Run in Google Colab (easiest; no install on your PC):
    !pip -q install requests pillow
    !python gbif_download.py --out /content/drive/MyDrive/IsdaYou/Cebu_raw --per-class 400

Options:
    --out DIR          where the class folders are created
    --per-class N      images to download per class (default 400; about half are
                       usually usable after checking)
    --only NAME ...    download only these classes, e.g. --only "Sardines" "Anchovies"
    --no-specimens     skip preserved museum specimens
    --ph-first         try records from the Philippines first (default on)

After downloading: open each folder with "Large icons" and DELETE images that are
not a single landed/market fish of that class (drawings, cooked fish, underwater
schools, maps, text, wrong species). Then run count_dataset.py --clean --resplit.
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

API = "https://api.gbif.org/v1"
HEADERS = {"User-Agent": "IsdaYou-student-project/1.0 (BSCS 3A, educational use)"}
ALLOWED = {"CC0_1_0", "CC_BY_4_0", "CC_BY_NC_4_0"}

# Folder name -> scientific names (genus, species or family) that belong to it.
# Based on PSA 2025 Marine Municipal Fisheries production for Cebu.
CLASSES = {
    "Anchovies":        ["Stolephorus"],                              # Dilis
    "Siganid":          ["Siganus"],                                  # Samaral / Danggit
    "Sardines":         ["Sardinella lemuru", "Sardinella fimbriata", "Sardinella"],  # Tamban / Tunsoy
    "Mackerel":         ["Rastrelliger kanagurta", "Rastrelliger brachysoma"],        # Alumahan / Hasa-hasa
    "Big-eyed Scad":    ["Selar crumenophthalmus"],                   # Matangbaka
    "Threadfin Bream":  ["Nemipterus"],                               # Bisugo
    "Small Tuna":       ["Euthynnus affinis", "Auxis thazard", "Auxis rochei"],       # Bonito / Tulingan
    "Snapper":          ["Lutjanus"],                                 # Maya-maya
    "Goatfish":         ["Mullidae"],                                 # Saramulyete
    "Roundscad":        ["Decapterus macrosoma", "Decapterus"],       # Galunggong
    "Flying Fish":      ["Exocoetidae"],                              # Bolador
    "Parrotfish":       ["Scaridae"],                                 # Loro
    "Grouper":          ["Epinephelus"],                              # Lapu-lapu
    "Cavalla":          ["Caranx"],                                   # Talakitok
}
RANKS = {"Mullidae": "FAMILY", "Exocoetidae": "FAMILY", "Scaridae": "FAMILY"}


def get(url, **params):
    for attempt in range(4):
        try:
            r = requests.get(url, params=params, headers=HEADERS, timeout=30)
            if r.status_code == 200:
                return r
            if r.status_code in (429, 500, 502, 503):
                time.sleep(5 * (attempt + 1))
                continue
            return None
        except requests.RequestException:
            time.sleep(3 * (attempt + 1))
    return None


def taxon_key(name):
    """Match a scientific name to a GBIF taxon key, restricted to ray-finned fishes."""
    params = {"name": name, "class": "Actinopterygii", "strict": "true"}
    if name in RANKS:
        params["rank"] = RANKS[name]
    elif " " not in name:
        params["rank"] = "GENUS"
    r = get(f"{API}/species/match", **params)
    if not r:
        return None
    j = r.json()
    if j.get("matchType") in ("EXACT", "FUZZY") and j.get("usageKey"):
        return j["usageKey"]
    return None


def occurrences(key, country=None, specimens=True):
    """Yield occurrence records with still images and an allowed licence."""
    offset = 0
    while True:
        params = {"taxonKey": key, "mediaType": "StillImage", "limit": 300, "offset": offset,
                  "license": list(ALLOWED)}
        if country:
            params["country"] = country
        if not specimens:
            params["basisOfRecord"] = ["HUMAN_OBSERVATION", "MACHINE_OBSERVATION", "OBSERVATION"]
        r = get(f"{API}/occurrence/search", **params)
        if not r:
            return
        j = r.json()
        for rec in j.get("results", []):
            yield rec
        if j.get("endOfRecords", True):
            return
        offset += 300
        time.sleep(0.5)


def image_license(media, rec):
    """GBIF gives licences as URLs or codes; map them to our allowed codes."""
    raw = (media.get("license") or rec.get("license") or "").lower().replace("_", "-")
    if "publicdomain/zero" in raw or "cc0" in raw:
        return "CC0_1_0"
    if "-nd" in raw or "-sa" in raw:
        return None
    if "by-nc" in raw:
        return "CC_BY_NC_4_0"
    if "/by/" in raw or raw.startswith("cc-by-4") or raw == "cc-by":
        return "CC_BY_4_0"
    return None  # anything else (ND, SA, all rights reserved, unknown) is skipped


def save_image(url, path):
    r = get(url)
    if not r:
        return False
    try:
        im = Image.open(io.BytesIO(r.content))
        im = im.convert("RGB")
    except Exception:
        return False
    if min(im.size) < 200:
        return False
    if max(im.size) > 1600:
        im.thumbnail((1600, 1600))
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
    ap.add_argument("--no-specimens", action="store_true")
    ap.add_argument("--no-ph-first", action="store_true")
    a = ap.parse_args()

    os.makedirs(a.out, exist_ok=True)
    src_path = os.path.join(a.out, "sources.csv")
    new_file = not os.path.exists(src_path)
    done = load_seen(src_path)
    src = open(src_path, "a", newline="", encoding="utf-8")
    w = csv.writer(src)
    if new_file:
        w.writerow(["class", "file", "scientific_name", "gbif_occurrence", "image_url", "license",
                    "creator", "rights_holder", "country", "basis_of_record", "dataset"])

    classes = {k: v for k, v in CLASSES.items() if not a.only or k in a.only}
    for cls, names in classes.items():
        folder = os.path.join(a.out, cls)
        os.makedirs(folder, exist_ok=True)
        have = len([f for f in os.listdir(folder) if f.lower().endswith(".jpg")])
        seen = set()
        print(f"\n== {cls}: {have} already, target {a.per_class}")
        keys = [(n, taxon_key(n)) for n in names]
        for n, k in keys:
            print(f"   {n}: taxonKey {k}")
        passes = [None] if a.no_ph_first else ["PH", None]   # Philippines first, then worldwide
        for country in passes:
            for n, k in keys:
                if not k or have >= a.per_class:
                    continue
                for rec in occurrences(k, country, specimens=not a.no_specimens):
                    if have >= a.per_class:
                        break
                    for m in rec.get("media", []):
                        url = m.get("identifier")
                        if m.get("type") != "StillImage" or not url or url in seen or url in done:
                            continue
                        seen.add(url)
                        lic = image_license(m, rec)
                        if lic not in ALLOWED:
                            continue
                        name = f"{rec.get('key')}_{hashlib.md5(url.encode()).hexdigest()[:8]}.jpg"
                        path = os.path.join(folder, name)
                        if os.path.exists(path):
                            continue
                        if save_image(url, path):
                            have += 1
                            w.writerow([cls, name, rec.get("scientificName"),
                                        f"https://www.gbif.org/occurrence/{rec.get('key')}", url, lic,
                                        m.get("creator", ""), m.get("rightsHolder", ""), rec.get("countryCode", ""),
                                        rec.get("basisOfRecord", ""), rec.get("datasetName", rec.get("datasetKey", ""))])
                            src.flush()
                            if have % 25 == 0:
                                print(f"   {cls}: {have}")
                        time.sleep(0.2)
                        break  # one image per occurrence keeps the set varied
        print(f"   {cls}: done, {have} images")
    src.close()
    n = write_kept(a.out, src_path)
    print(f"\nFinished. {n} images kept in total; licences and authors are in {os.path.join(a.out, 'sources_kept.csv')}")


if __name__ == "__main__":
    sys.exit(main())
