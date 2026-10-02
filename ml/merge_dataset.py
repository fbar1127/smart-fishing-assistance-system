"""
IsdaYou — merge the 31-class Laguna dataset and the 14 Cebu classes into one 45-class dataset.

    Laguna:  FishImgDataset_clean/{train,val,test}/<Class>/   -> copied AS IS (same split as before,
             so the earlier Laguna test results stay comparable)
    Cebu:    Cebu_raw/<Class>/                                  -> new stratified 70/15/15 split
    Output:  FishImgDataset_45/{train,val,test}/<Class>/  (+ split_manifest.csv, split_counts.csv)

Cebu photos of the SAME observation (same fish, several photos) always go to the same split,
so the test set never contains a fish the model saw during training. The group is read from the
file name: inat<obs>_..., <gbif key>_..., gbif<key>_..., own_<fish>_... ; Commons photos are
each their own group.

Colab:
    !python merge_dataset.py --laguna /content/drive/MyDrive/IsdaYou/FishImgDataset_clean \\
        --cebu /content/drive/MyDrive/IsdaYou/Cebu_raw --out /content/FishImgDataset_45 --zip \\
        /content/drive/MyDrive/IsdaYou/FishImgDataset_45.zip

Writing to /content (Colab's own disk) and zipping to Drive is much faster than writing
11,000 files straight into Drive. Upload the zip to Kaggle as a new dataset for training.
"""
import argparse
import csv
import os
import random
import shutil
import sys
from collections import defaultdict

EXTS = (".jpg", ".jpeg", ".png", ".bmp")
SPLITS = ("train", "val", "test")


def group_of(fname):
    stem = os.path.splitext(fname)[0]
    parts = stem.split("_")
    if parts[0] == "commons" or len(parts) == 1:
        return stem                                   # every Commons photo is its own group
    if parts[0] == "own" and len(parts) >= 3:
        return "_".join(parts[:2])                    # own_fish01_a.jpg + own_fish01_b.jpg -> own_fish01
    return parts[0]                                   # inat123 / gbif456 / 789 (GBIF key)


def split_groups(groups, ratios, rng):
    """Assign whole groups to splits so each split gets close to its share of IMAGES."""
    items = list(groups.items())
    rng.shuffle(items)
    total = sum(len(v) for _, v in items)
    want = {"test": ratios[2] * total, "val": ratios[1] * total}
    got = {"train": 0, "val": 0, "test": 0}
    out = {}
    for g, files in items:
        if got["test"] < want["test"]:
            s = "test"
        elif got["val"] < want["val"]:
            s = "val"
        else:
            s = "train"
        out[g] = s
        got[s] += len(files)
    return out, got


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--laguna", required=True)
    ap.add_argument("--cebu", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--zip", help="also write the merged dataset as this .zip file (e.g. on Drive)")
    ap.add_argument("--seed", type=int, default=42)
    ap.add_argument("--ratios", type=float, nargs=3, default=[0.70, 0.15, 0.15])
    ap.add_argument("--min", type=int, default=100, help="refuse Cebu classes smaller than this")
    a = ap.parse_args()

    if os.path.exists(a.out) and os.listdir(a.out):
        sys.exit(f"{a.out} already exists and is not empty - delete it first or choose another --out")

    laguna = sorted(d for d in os.listdir(os.path.join(a.laguna, "train"))
                    if os.path.isdir(os.path.join(a.laguna, "train", d)))
    cebu = sorted(d for d in os.listdir(a.cebu)
                  if os.path.isdir(os.path.join(a.cebu, d)) and not d.startswith("_"))
    clash = set(laguna) & set(cebu)
    if clash:
        sys.exit(f"Class names used in both datasets: {sorted(clash)} - rename one first")
    print(f"Laguna classes: {len(laguna)}   Cebu classes: {len(cebu)}   total: {len(laguna) + len(cebu)}")

    known = set()
    src_csv = os.path.join(a.cebu, "sources.csv")
    if os.path.exists(src_csv):
        with open(src_csv, newline="", encoding="utf-8") as fh:
            known = {r["file"] for r in csv.DictReader(fh)}

    manifest, counts, unknown = [], defaultdict(lambda: {s: 0 for s in SPLITS}), []

    # 1) Laguna: copy each split as it is
    for s in SPLITS:
        for c in laguna:
            src = os.path.join(a.laguna, s, c)
            if not os.path.isdir(src):
                continue
            dst = os.path.join(a.out, s, c)
            os.makedirs(dst, exist_ok=True)
            for f in sorted(os.listdir(src)):
                if f.lower().endswith(EXTS):
                    shutil.copy2(os.path.join(src, f), os.path.join(dst, f))
                    manifest.append(["Laguna", c, f, s, "FishImgDataset (Kaggle)"])
                    counts[c][s] += 1
        print(f"Laguna {s}: copied")

    # 2) Cebu: grouped, stratified split per class
    rng = random.Random(a.seed)
    for c in cebu:
        files = sorted(f for f in os.listdir(os.path.join(a.cebu, c)) if f.lower().endswith(EXTS))
        if len(files) < a.min:
            sys.exit(f"Cebu class {c} has only {len(files)} photos (< --min {a.min})")
        groups = defaultdict(list)
        for f in files:
            groups[group_of(f)].append(f)
            if f not in known:
                unknown.append(f"{c}/{f}")
        assign, got = split_groups(groups, a.ratios, rng)
        for g, fs in groups.items():
            s = assign[g]
            dst = os.path.join(a.out, s, c)
            os.makedirs(dst, exist_ok=True)
            for f in fs:
                shutil.copy2(os.path.join(a.cebu, c, f), os.path.join(dst, f))
                manifest.append(["Cebu", c, f, s, "team photo" if f not in known else "online (sources_kept.csv)"])
                counts[c][s] += 1
        print(f"Cebu {c:18} {len(files):4} photos in {len(groups):4} groups -> "
              f"train {got['train']}, val {got['val']}, test {got['test']}")

    with open(os.path.join(a.out, "split_manifest.csv"), "w", newline="", encoding="utf-8") as fh:
        w = csv.writer(fh)
        w.writerow(["dataset", "class", "file", "split", "source"])
        w.writerows(manifest)
    with open(os.path.join(a.out, "split_counts.csv"), "w", newline="", encoding="utf-8") as fh:
        w = csv.writer(fh)
        w.writerow(["dataset", "class", "train", "val", "test", "total"])
        for c in laguna + cebu:
            n = counts[c]
            w.writerow(["Laguna" if c in laguna else "Cebu", c, n["train"], n["val"], n["test"], sum(n.values())])

    tot = {s: sum(counts[c][s] for c in counts) for s in SPLITS}
    lag = {s: sum(counts[c][s] for c in laguna) for s in SPLITS}
    ceb = {s: sum(counts[c][s] for c in cebu) for s in SPLITS}
    print("\n            train    val   test  total")
    for name, d in (("Laguna", lag), ("Cebu", ceb), ("TOTAL", tot)):
        print(f"{name:8} {d['train']:7} {d['val']:6} {d['test']:6} {sum(d.values()):6}")
    if unknown:
        print(f"\n{len(unknown)} Cebu photos are not in sources.csv (no licence record). "
              f"Keep them only if they are the team's own photos:")
        for u in unknown:
            print("   ", u)

    if a.zip:
        base = a.zip[:-4] if a.zip.lower().endswith(".zip") else a.zip
        print(f"\nZipping to {base}.zip ...")
        shutil.make_archive(base, "zip", a.out)
        print("done")


if __name__ == "__main__":
    sys.exit(main())
