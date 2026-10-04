# App assets

| File | Where it comes from | Who |
|---|---|---|
| `species_classifier.tflite` | DenseNet121 FP16, 45 classes (31 Laguna + 14 Cebu), 13.5 MB. Copied in for Step 7. | Troy |
| `labels.txt` | From the same training run. 45 lines sorted A–Z (0 = Anchovies … 44 = Tilapia) = model output order. **Not** the species id. | Troy |
| `species.json` | The species library. `index` = stable species id = Supabase `species.id` (Laguna 0 = Bangus … 30 = Tilapia; Cebu 31–44). The app matches it to labels.txt by `commonName`, so names must equal the labels. | Diana (content from Jake and Franc) |
