"""
IsdaYou — final automatic check of the kept Cebu photos, BEFORE the human check.

It does NOT decide anything for you. It MOVES suspicious photos (never deletes) to

    Cebu_raw/_check/<Class>/<reason>/

so the team only has to look at those instead of every photo. Reasons, in priority order:

    duplicate      same or nearly the same photo already exists (iNat and GBIF often share photos).
                   The biggest copy stays in the class folder; the extra copies are moved.
    conflict       the same photo is in TWO different class folders -> a human picks the right one
    no_fish        the fish detector found no fish at all
    tiny           the fish box covers less than --min-area of the photo (default 10 %)
    wrong_species  BioCLIP thinks it is confidently another species (folder name: maybe_<other>)
    partial        CLIP thinks only part of a fish is visible (head only, cut, half body)
    dirty          CLIP thinks the fish is covered in dirt / sand / mud

Then, for each folder in _check/: good photo -> move it back to Cebu_raw/<Class>/,
bad photo -> move it to Cebu_raw/_rejected/<Class>/manual/.
Everything is listed in Cebu_raw/final_check_report.csv with its scores.

Colab — use a GPU (Runtime > Change runtime type > T4 GPU), on CPU this takes hours:
    !pip -q install open_clip_torch
    !python final_check.py --root /content/drive/MyDrive/IsdaYou/Cebu_raw --dry-run   # report only
    !python final_check.py --root /content/drive/MyDrive/IsdaYou/Cebu_raw             # move files

Options:
    --only NAME ...       only these class folders (duplicates are still checked across all)
    --dup-dist 6          max difference (0-64) between two photo fingerprints to call them duplicates
    --min-area 0.05       fish box smaller than this share of the photo = tiny
    --min-fish 0.05       detector score below this = no fish found
    --species-conf 0.80   BioCLIP must be at least this sure of ANOTHER class ...
    --own-max 0.05        ... AND give the folder's own class less than this, to flag wrong_species
    --partial 0.80        CLIP score needed to flag partial
    --dirty 0.90          CLIP score needed to flag dirty (spots/blotches on goatfish, grouper and
                          tuna look like dirt to CLIP, so this is kept high)
Look-alike pairs BioCLIP cannot separate (Big-eyed Scad/Roundscad, Small Tuna/skipjack,
Anchovies or Sardines/sprats) are never flagged as wrong_species - the human check handles them.
Defaults were tuned on the first dry run (Oct 1, 3,561 photos).
    --skip NAME ...       skip checks: dup detect species quality
"""
import argparse
import csv
import os
import shutil
import sys
from collections import defaultdict

import numpy as np
from PIL import Image, ImageOps

EXTS = (".jpg", ".jpeg", ".png")

# BioCLIP prompts per class: scientific names (BioCLIP was trained on taxonomic names) + common name.
SPECIES = {
    "Anchovies":       [("Stolephorus", "anchovy")],
    "Big-eyed Scad":   [("Selar crumenophthalmus", "bigeye scad")],
    "Cavalla":         [("Caranx", "trevally"), ("Caranx ignobilis", "giant trevally"),
                        ("Caranx sexfasciatus", "bigeye trevally")],
    "Flying Fish":     [("Exocoetidae", "flying fish"), ("Cheilopogon", "flying fish")],
    "Goatfish":        [("Mullidae", "goatfish"), ("Parupeneus", "goatfish"), ("Upeneus", "goatfish")],
    "Grouper":         [("Epinephelus", "grouper")],
    "Mackerel":        [("Rastrelliger kanagurta", "Indian mackerel"), ("Rastrelliger brachysoma", "short mackerel")],
    "Parrotfish":      [("Scarus", "parrotfish"), ("Chlorurus", "parrotfish"), ("Hipposcarus", "parrotfish")],
    "Roundscad":       [("Decapterus", "round scad"), ("Decapterus macrosoma", "shortfin scad")],
    "Sardines":        [("Sardinella", "sardine"), ("Sardinella lemuru", "Bali sardinella")],
    "Siganid":         [("Siganus", "rabbitfish")],
    "Small Tuna":      [("Euthynnus affinis", "kawakawa"), ("Auxis thazard", "frigate tuna"),
                        ("Auxis rochei", "bullet tuna")],
    "Snapper":         [("Lutjanus", "snapper")],
    "Threadfin Bream": [("Nemipterus", "threadfin bream")],
}
# Look-alikes that are NOT one of our classes. A photo that matches these is flagged as maybe_<name>.
OTHERS = {
    "Spanish mackerel": [("Scomberomorus", "Spanish mackerel")],
    "Skipjack/Big tuna": [("Katsuwonus pelamis", "skipjack tuna"), ("Thunnus", "tuna")],
    "Emperor":          [("Lethrinus", "emperor fish")],
    "Coral trout":      [("Plectropomus", "coral trout")],
    "Mullet":           [("Mugilidae", "mullet")],
    "Fusilier":         [("Caesionidae", "fusilier")],
    "Herring/Sprat":    [("Spratelloides", "sprat"), ("Clupeidae", "herring")],
    "Barracuda":        [("Sphyraena", "barracuda")],
}
# (folder class, BioCLIP guess) pairs that look too alike for BioCLIP -> never flagged.
LOOKALIKE = {("Big-eyed Scad", "Roundscad"), ("Roundscad", "Big-eyed Scad"),
             ("Small Tuna", "Skipjack/Big tuna"), ("Anchovies", "Herring/Sprat"),
             ("Sardines", "Herring/Sprat")}
QUALITY = {
    "partial": ["a photo of only the head of a fish", "a photo of a fish cut in half",
                "a photo of fish steaks or fish pieces", "a close-up photo of part of a fish"],
    "dirty":   ["a photo of a fish covered in dirt", "a photo of a fish covered in sand",
                "a photo of a muddy fish"],
    "ok":      ["a photo of a whole clean fish", "a clear side view photo of a whole fish",
                "a photo of a whole fresh fish on a table"],
}


def as_tensor(out, kind):
    """Newer transformers versions may return an output object instead of a tensor."""
    import torch
    if torch.is_tensor(out):
        return out
    for name in (f"{kind}_embeds", "pooler_output", "last_hidden_state"):
        v = getattr(out, name, None)
        if v is not None:
            return v if v.dim() == 2 else v[:, 0]
    return out[0]


def dhash(path, size=8):
    """64-bit difference hash: survives resizing and re-compression, so it finds re-uploads."""
    with Image.open(path) as im:
        im = ImageOps.exif_transpose(im).convert("L").resize((size + 1, size), Image.LANCZOS)
        a = np.asarray(im, dtype=np.int16)
    bits = (a[:, 1:] > a[:, :-1]).flatten()
    return int("".join("1" if b else "0" for b in bits), 2)


def find_duplicates(items, max_dist):
    """items: list of (cls, file, path). Returns {index: reason} for the copies to move."""
    hashes, sizes, keep = [], [], []
    for i, (_, _, p) in enumerate(items):
        try:
            hashes.append(dhash(p))
            with Image.open(p) as im:
                sizes.append(im.size[0] * im.size[1])
            keep.append(i)
        except Exception:
            pass
    if not keep:
        return {}
    h = np.array(hashes, dtype=np.uint64)
    n = len(h)
    parent = list(range(n))

    def find(x):
        while parent[x] != x:
            parent[x] = parent[parent[x]]
            x = parent[x]
        return x

    for i in range(n - 1):                         # n is a few thousand -> fast enough with numpy
        x = np.bitwise_xor(h[i + 1:], h[i])
        d = np.unpackbits(x.view(np.uint8).reshape(-1, 8), axis=1).sum(axis=1)   # bits that differ
        for j in np.nonzero(d <= max_dist)[0]:
            a, b = find(i), find(i + 1 + int(j))
            if a != b:
                parent[b] = a
    groups = defaultdict(list)
    for k in range(n):
        groups[find(k)].append(k)
    out = {}
    for g in groups.values():
        if len(g) < 2:
            continue
        classes = {items[keep[k]][0] for k in g}
        if len(classes) > 1:                      # same photo in different classes -> human decides
            for k in g:
                out[keep[k]] = "conflict"
            continue
        best = max(g, key=lambda k: sizes[k])     # keep the largest copy
        for k in g:
            if k != best:
                out[keep[k]] = "duplicate"
    return out


def load_images(paths):
    imgs, ok = [], []
    for p in paths:
        try:
            with Image.open(p) as im:
                imgs.append(ImageOps.exif_transpose(im).convert("RGB"))
            ok.append(p)
        except Exception:
            pass
    return imgs, ok


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--root", required=True)
    ap.add_argument("--only", nargs="*")
    ap.add_argument("--dup-dist", type=int, default=6)
    ap.add_argument("--min-area", type=float, default=0.05)
    ap.add_argument("--min-fish", type=float, default=0.05)
    ap.add_argument("--species-conf", type=float, default=0.80)
    ap.add_argument("--own-max", type=float, default=0.05)
    ap.add_argument("--partial", type=float, default=0.80)
    ap.add_argument("--dirty", type=float, default=0.90)
    ap.add_argument("--batch", type=int, default=16)
    ap.add_argument("--skip", nargs="*", default=[])
    ap.add_argument("--dry-run", action="store_true")
    a = ap.parse_args()

    all_classes = [d for d in sorted(os.listdir(a.root))
                   if os.path.isdir(os.path.join(a.root, d)) and not d.startswith("_")]
    classes = [c for c in all_classes if not a.only or c in a.only]
    items = []                                     # (cls, file, path) for ALL classes (for duplicates)
    for c in all_classes:
        folder = os.path.join(a.root, c)
        for f in sorted(os.listdir(folder)):
            if f.lower().endswith(EXTS):
                items.append((c, f, os.path.join(folder, f)))
    print(f"{len(items)} photos in {len(all_classes)} class folders; checking {len(classes)} classes")

    rows = {i: {"class": c, "file": f} for i, (c, f, _) in enumerate(items) if c in classes}
    flags = defaultdict(list)                      # index -> list of reasons

    # 1) duplicates (across every class folder)
    if "dup" not in a.skip:
        print("1/4 duplicates ...")
        for i, why in find_duplicates(items, a.dup_dist).items():
            if i in rows:
                flags[i].append(why)

    todo = [i for i in rows if "duplicate" not in flags[i]]

    import torch
    dev = "cuda" if torch.cuda.is_available() else "cpu"
    print("device:", dev, "" if dev == "cuda" else "(slow - switch the runtime to a T4 GPU if you can)")

    # 2) fish detector: no fish / tiny fish
    if "detect" not in a.skip:
        print("2/4 fish size (OWL-ViT) ...")
        from transformers import OwlViTForObjectDetection, OwlViTProcessor
        det_p = OwlViTProcessor.from_pretrained("google/owlvit-base-patch32")
        det_m = OwlViTForObjectDetection.from_pretrained("google/owlvit-base-patch32").to(dev).eval()
        for s in range(0, len(todo), a.batch):
            idx = todo[s:s + a.batch]
            imgs, ok = load_images([items[i][2] for i in idx])
            idx = [i for i in idx if items[i][2] in ok]
            if not imgs:
                continue
            with torch.no_grad():
                x = det_p(text=[["a photo of a fish"]] * len(imgs), images=imgs, return_tensors="pt").to(dev)
                o = det_m(**x)
            scores = torch.sigmoid(o.logits[..., 0]).cpu()          # (batch, boxes)
            boxes = o.pred_boxes.cpu()                              # cx, cy, w, h (0-1 of the photo)
            for k, i in enumerate(idx):
                b = int(scores[k].argmax())
                sc = float(scores[k, b])
                area = float(boxes[k, b, 2] * boxes[k, b, 3])
                rows[i].update(fish_score=f"{sc:.3f}", fish_area=f"{area:.3f}")
                if sc < a.min_fish:
                    flags[i].append("no_fish")
                elif area < a.min_area:
                    flags[i].append("tiny")
        del det_m

    # 3) species with BioCLIP
    if "species" not in a.skip:
        print("3/4 species (BioCLIP) ...")
        import open_clip
        bm, _, bpre = open_clip.create_model_and_transforms("hf-hub:imageomics/bioclip")
        btok = open_clip.get_tokenizer("hf-hub:imageomics/bioclip")
        bm = bm.to(dev).eval()
        labels, texts = [], []
        for name, lst in list(SPECIES.items()) + list(OTHERS.items()):
            for sci, common in lst:
                labels.append(name)
                texts.append(f"a photo of {sci} with common name {common}.")
        names = sorted(set(labels))
        with torch.no_grad():
            t = bm.encode_text(btok(texts).to(dev))
            t = t / t.norm(dim=-1, keepdim=True)
        scale = bm.logit_scale.exp()
        for s in range(0, len(todo), a.batch):
            idx = todo[s:s + a.batch]
            imgs, ok = load_images([items[i][2] for i in idx])
            idx = [i for i in idx if items[i][2] in ok]
            if not imgs:
                continue
            with torch.no_grad():
                f = bm.encode_image(torch.stack([bpre(im) for im in imgs]).to(dev))
                f = f / f.norm(dim=-1, keepdim=True)
                p = (scale * f @ t.T).softmax(dim=-1).cpu()
            for k, i in enumerate(idx):
                g = defaultdict(float)
                for lab, v in zip(labels, p[k].tolist()):
                    g[lab] += v
                top = max(g, key=g.get)
                own = g[items[i][0]]
                rows[i].update(own_species=f"{own:.3f}", best_species=top, best_p=f"{g[top]:.3f}")
                if top != items[i][0] and (items[i][0], top) not in LOOKALIKE \
                        and g[top] >= a.species_conf and own < a.own_max:
                    flags[i].append("wrong_species:" + top)
        del bm

    # 4) partial / dirty with the same CLIP as filter_images.py
    if "quality" not in a.skip:
        print("4/4 half body / dirt (CLIP) ...")
        from transformers import CLIPModel, CLIPProcessor
        cm = CLIPModel.from_pretrained("openai/clip-vit-base-patch32").to(dev).eval()
        cp = CLIPProcessor.from_pretrained("openai/clip-vit-base-patch32")
        groups, texts = [], []
        for g, ps in QUALITY.items():
            groups += [g] * len(ps)
            texts += ps
        with torch.no_grad():
            t = as_tensor(cm.get_text_features(**cp(text=texts, return_tensors="pt", padding=True).to(dev)), "text")
            t = t / t.norm(dim=-1, keepdim=True)
        scale = cm.logit_scale.exp()
        for s in range(0, len(todo), a.batch):
            idx = todo[s:s + a.batch]
            imgs, ok = load_images([items[i][2] for i in idx])
            idx = [i for i in idx if items[i][2] in ok]
            if not imgs:
                continue
            with torch.no_grad():
                f = as_tensor(cm.get_image_features(**cp(images=imgs, return_tensors="pt").to(dev)), "image")
                f = f / f.norm(dim=-1, keepdim=True)
                p = (scale * f @ t.T).softmax(dim=-1).cpu()
            for k, i in enumerate(idx):
                g = defaultdict(float)
                for lab, v in zip(groups, p[k].tolist()):
                    g[lab] += v
                rows[i].update(p_partial=f"{g['partial']:.3f}", p_dirty=f"{g['dirty']:.3f}")
                for why, limit in (("partial", a.partial), ("dirty", a.dirty)):
                    if g[why] >= limit:
                        flags[i].append(why)

    # move + report
    order = ["duplicate", "conflict", "no_fish", "tiny", "wrong_species", "partial", "dirty"]
    cols = ["class", "file", "decision", "reasons", "fish_score", "fish_area",
            "own_species", "best_species", "best_p", "p_partial", "p_dirty"]
    counts = defaultdict(lambda: defaultdict(int))
    with open(os.path.join(a.root, "final_check_report.csv"), "w", newline="", encoding="utf-8") as fh:
        w = csv.DictWriter(fh, fieldnames=cols, extrasaction="ignore")
        w.writeheader()
        for i, r in rows.items():
            reasons = flags.get(i, [])
            r["reasons"] = ";".join(reasons)
            if reasons:
                main_r = min(reasons, key=lambda x: order.index(x.split(":")[0]))
                kind = main_r.split(":")[0]
                folder = "maybe_" + main_r.split(":")[1].replace("/", "-").replace(" ", "_") \
                    if kind == "wrong_species" else kind
                r["decision"] = "check/" + folder
                counts[r["class"]][kind] += 1
                if not a.dry_run:
                    dest = os.path.join(a.root, "_check", r["class"], folder)
                    os.makedirs(dest, exist_ok=True)
                    shutil.move(items[i][2], os.path.join(dest, r["file"]))
            else:
                r["decision"] = "ok"
                counts[r["class"]]["ok"] += 1
            w.writerow(r)

    print(f"\n{'class':16} {'ok':>5} " + " ".join(f"{k[:9]:>9}" for k in order))
    for c in classes:
        print(f"{c:16} {counts[c]['ok']:5} " + " ".join(f"{counts[c][k]:9}" for k in order))
    print("\n" + ("DRY RUN - nothing was moved. " if a.dry_run else "Flagged photos are in _check/<Class>/<reason>/. ")
          + f"Report: {os.path.join(a.root, 'final_check_report.csv')}")


if __name__ == "__main__":
    sys.exit(main())
