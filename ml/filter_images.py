"""
IsdaYou — automatically sort out bad training photos with CLIP (zero-shot, no training needed).

CLIP compares each photo with short text descriptions ("an underwater photo of a fish",
"a dead fish lying on a table", ...) and says which description fits best. We use that to
MOVE — never delete — bad photos out of the class folders:

    Cebu_raw/<Class>/                      kept photos (good for training)
    Cebu_raw/_rejected/<Class>/<reason>/   underwater, pile, cooked, drawing, jar, no_fish
    Cebu_raw/_review/<Class>/              CLIP was unsure -> a human decides
    Cebu_raw/filter_report.csv             every photo, its scores and the decision

The downloaders count only photos inside Cebu_raw/<Class>/, and they never re-download a photo
listed in sources.csv, so after filtering you can simply re-run them to top classes up.

Colab (GPU runtime is faster, CPU also works):
    !python filter_images.py --root /content/drive/MyDrive/IsdaYou/Cebu_raw --dry-run   # report only
    !python filter_images.py --root /content/drive/MyDrive/IsdaYou/Cebu_raw             # move files

Options:
    --only NAME ...     only these class folders
    --keep 0.50         minimum "good photo" score to keep (higher = stricter)
    --reject 0.50       minimum score of one bad reason to reject
    --dry-run           write filter_report.csv but move nothing
    --pile-ok NAME ...  classes where a pile of the same fish is normal (default Anchovies Sardines)
CLIP is good at "underwater vs out of water" and "photo vs drawing", but it cannot check the
SPECIES. Always look through the kept photos once, and through _review/.
"""
import argparse
import csv
import os
import shutil
import sys

import torch
from PIL import Image
from transformers import CLIPModel, CLIPProcessor

MODEL = "openai/clip-vit-base-patch32"

GOOD = [
    "a photo of a dead fish lying on a table",
    "a photo of a fish for sale at a fish market",
    "a photo of a fish held in a person's hand",
    "a photo of a freshly caught fish on a boat",
    "a photo of a fish on ice",
    "a photo of a fish specimen on a white background",
    "a close-up side view photo of a whole fish out of the water",
]
BAD = {
    "underwater": ["an underwater photo of a fish swimming in the sea",
                   "a photo of fish swimming on a coral reef",
                   "a photo of a school of fish underwater",
                   "a photo of a fish in an aquarium"],
    "pile":       ["a pile of many fish", "a basket full of many fish", "many fish mixed together at a market"],
    "cooked":     ["a cooked fish dish on a plate", "fried fish", "grilled fish", "fish fillets on a cutting board"],
    "drawing":    ["a drawing or illustration of a fish", "a scientific diagram", "a page of text", "a map"],
    "jar":        ["a preserved fish in a glass jar of liquid"],
    "no_fish":    ["a photo with no fish in it", "a photo of a landscape", "a photo of a person's face"],
}
# For these classes a pile of the SAME small fish is normal, so "pile" is not a reason to reject.
PILE_OK = {"Anchovies", "Sardines"}   # default; change with --pile-ok


def as_tensor(out, kind):
    """Newer transformers versions may return an output object instead of a tensor."""
    if torch.is_tensor(out):
        return out
    for name in (f"{kind}_embeds", "pooler_output", "last_hidden_state"):
        v = getattr(out, name, None)
        if v is not None:
            return v if v.dim() == 2 else v[:, 0]
    return out[0]


def prompts():
    texts, groups = list(GOOD), ["good"] * len(GOOD)
    for g, ps in BAD.items():
        texts += ps
        groups += [g] * len(ps)
    return texts, groups


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--root", required=True)
    ap.add_argument("--only", nargs="*")
    ap.add_argument("--keep", type=float, default=0.50)
    ap.add_argument("--reject", type=float, default=0.50)
    ap.add_argument("--batch", type=int, default=32)
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--pile-ok", nargs="*", default=sorted(PILE_OK),
                    help="classes where a pile of the same fish is a normal photo (default: Anchovies Sardines)")
    a = ap.parse_args()

    dev = "cuda" if torch.cuda.is_available() else "cpu"
    print("device:", dev)
    model = CLIPModel.from_pretrained(MODEL).to(dev).eval()
    proc = CLIPProcessor.from_pretrained(MODEL)
    texts, groups = prompts()
    with torch.no_grad():
        t = proc(text=texts, return_tensors="pt", padding=True).to(dev)
        tfeat = as_tensor(model.get_text_features(**t), "text")
        tfeat = tfeat / tfeat.norm(dim=-1, keepdim=True)
    scale = model.logit_scale.exp()
    names = sorted(set(groups))

    classes = [d for d in sorted(os.listdir(a.root))
               if os.path.isdir(os.path.join(a.root, d)) and not d.startswith("_")]
    if a.only:
        classes = [c for c in classes if c in a.only]

    report = open(os.path.join(a.root, "filter_report.csv"), "w", newline="", encoding="utf-8")
    w = csv.writer(report)
    w.writerow(["class", "file", "decision", "reason"] + [f"p_{n}" for n in names])
    totals = []
    for cls in classes:
        folder = os.path.join(a.root, cls)
        files = sorted(f for f in os.listdir(folder) if f.lower().endswith((".jpg", ".jpeg", ".png")))
        counts = {"keep": 0, "reject": 0, "review": 0}
        for i in range(0, len(files), a.batch):
            chunk = files[i:i + a.batch]
            imgs, ok = [], []
            for f in chunk:
                try:
                    imgs.append(Image.open(os.path.join(folder, f)).convert("RGB"))
                    ok.append(f)
                except Exception:
                    pass
            if not imgs:
                continue
            with torch.no_grad():
                x = proc(images=imgs, return_tensors="pt").to(dev)
                ifeat = as_tensor(model.get_image_features(**x), "image")
                ifeat = ifeat / ifeat.norm(dim=-1, keepdim=True)
                probs = (scale * ifeat @ tfeat.T).softmax(dim=-1).cpu()
            for f, p in zip(ok, probs):
                g = {n: 0.0 for n in names}
                for gi, pi in zip(groups, p.tolist()):
                    g[gi] += pi
                if cls in a.pile_ok:                       # a pile counts as a good photo here
                    g["good"] += g.pop("pile")
                    g["pile"] = 0.0
                bad = {k: v for k, v in g.items() if k != "good"}
                worst = max(bad, key=bad.get)
                if g["good"] >= a.keep:
                    decision, reason, dest = "keep", "", None
                elif bad[worst] >= a.reject:
                    decision, reason = "reject", worst
                    dest = os.path.join(a.root, "_rejected", cls, worst)
                else:
                    decision, reason = "review", worst
                    dest = os.path.join(a.root, "_review", cls)
                counts[decision] += 1
                w.writerow([cls, f, decision, reason] + [f"{g[n]:.3f}" for n in names])
                if dest and not a.dry_run:
                    os.makedirs(dest, exist_ok=True)
                    shutil.move(os.path.join(folder, f), os.path.join(dest, f))
        totals.append((cls, len(files), counts))
        print(f"{cls:18} total {len(files):4}  keep {counts['keep']:4}  reject {counts['reject']:4}  review {counts['review']:4}")
    report.close()
    print("\n" + ("DRY RUN — nothing was moved. " if a.dry_run else "") +
          f"Report: {os.path.join(a.root, 'filter_report.csv')}")


if __name__ == "__main__":
    sys.exit(main())
