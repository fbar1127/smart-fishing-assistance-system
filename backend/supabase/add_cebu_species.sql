-- IsdaYou: add the 14 Cebu species (ids 31-44). Run once: Supabase -> SQL Editor -> New query -> Run.
-- Laguna species keep ids 0-30. Facts from FishBase (see source column).

-- 1. Laguna species (ids 0-30), so a fresh database also gets all 45. Existing rows are left alone.
insert into species (id, common_name, advisory_type) values
  (0, 'Bangus', 'none'),
  (1, 'Big Head Carp', 'none'),
  (2, 'Black Spotted Barb', 'none'),
  (3, 'Catfish', 'none'),
  (4, 'Climbing Perch', 'none'),
  (5, 'Fourfinger Threadfin', 'none'),
  (6, 'Freshwater Eel', 'none'),
  (7, 'Glass Perchlet', 'none'),
  (8, 'Goby', 'none'),
  (9, 'Gold Fish', 'none'),
  (10, 'Gourami', 'none'),
  (11, 'Grass Carp', 'none'),
  (12, 'Green Spotted Puffer', 'none'),
  (13, 'Indian Carp', 'none'),
  (14, 'Indo-Pacific Tarpon', 'none'),
  (15, 'Jaguar Gapote', 'none'),
  (16, 'Janitor Fish', 'invasive'),
  (17, 'Knifefish', 'invasive'),
  (18, 'Long-Snouted Pipefish', 'none'),
  (19, 'Mosquito Fish', 'none'),
  (20, 'Mudfish', 'none'),
  (21, 'Mullet', 'none'),
  (22, 'Pangasius', 'none'),
  (23, 'Perch', 'none'),
  (24, 'Scat Fish', 'none'),
  (25, 'Silver Barb', 'none'),
  (26, 'Silver Carp', 'none'),
  (27, 'Silver Perch', 'none'),
  (28, 'Snakehead', 'none'),
  (29, 'Tenpounder', 'none'),
  (30, 'Tilapia', 'none')
on conflict (id) do nothing;

-- 2. Allow ids up to 44 (databases made with the old 0-30 schema), then add the Cebu species (ids 31-44)
alter table species drop constraint if exists species_id_check;
alter table species add constraint species_id_check check (id between 0 and 44);

insert into species (id, common_name, scientific_name, local_names, description, habitat, average_size, advisory_type, advisory_text, source) values
  (31, 'Anchovies', 'Stolephorus spp.', ARRAY['bali-bali (Visayan)', 'bolinao (Bikol)']::text[], 'Small, somewhat compressed fish with a slightly rounded belly and 0–5 small needle-like scutes in front of the pelvic fins; the tip of the upper jaw is pointed and reaches to or just past the rear edge of the preopercle.', 'Schools in coastal waters and also enters brackish water, 0–50 m.', 'Max 11.2 cm SL (S. commersonnii)', 'none', '', 'FishBase: https://www.fishbase.se/summary/Stolephorus-commersonnii.html ; https://www.fishbase.net.br/Country/CountrySpeciesSummary.php?c_code=608&id=566'),
  (32, 'Big-eyed Scad', 'Selar crumenophthalmus', ARRAY['adlo (Surigaonon)', 'anduhaw (Surigaonon)', 'atulay (Bikol)']::text[], 'Spindle-shaped, side-flattened body with 9 dorsal spines and 24–27 dorsal soft rays, and 3 anal spines with 21–23 anal soft rays.', 'Reef-associated; clear waters around islands and coastal waters, 0–170 m (usually 2–10 m), in large compact schools.', 'Max 70 cm TL; matures at about 17.7 cm', 'none', '', 'FishBase: https://www.fishbase.se/summary/Selar-crumenophthalmus.html ; https://www.fishbase.net.br/Country/CountrySpeciesSummary.php?c_code=608&id=387'),
  (33, 'Cavalla', 'Caranx spp.', ARRAY['bulubuktot (Tagalog)', 'bontok (Waray-waray)', 'bulatot (Surigaonon)']::text[], 'Large silvery-grey to black jack with a scaleless breast except for a small patch of scales in front of the pelvic fins; fish from coastal waters often have yellowish fins, brightest on the anal fin (C. ignobilis).', 'Clear lagoons and seaward reefs, 10–188 m; juveniles live in estuaries.', 'Common 100 cm TL; max 170 cm TL (C. ignobilis)', 'none', '', 'FishBase: https://www.fishbase.se/summary/Caranx-ignobilis.html ; https://www.fishbase.net.br/Country/CountrySpeciesSummary.php?c_code=608&id=1895'),
  (34, 'Flying Fish', 'Exocoetidae (Cypselurus spp., Cheilopogon spp.)', ARRAY['bangsi (Cebuano)']::text[], 'Can leap out of the water and glide long distances on its enlarged fins. Cheilopogon cyanopterus, for example, has a dark shiny blue back, silvery-white belly, bluish-black pectoral fins and a large black spot on the dorsal fin.', 'Surface waters near the coast and in the open sea, 0–20 m.', 'Common 20 cm TL; max 27 cm TL (Cypselurus poecilopterus)', 'none', '', 'FishBase: https://www.fishbase.se/summary/Cypselurus-poecilopterus.html ; https://www.fishbase.se/summary/Cheilopogon-cyanopterus.html'),
  (35, 'Goatfish', 'Mullidae (Parupeneus spp., Upeneus spp.)', ARRAY['amarilis (Bikol)', 'agingoy (Bikol)']::text[], 'Has chin barbels. Parupeneus barberinus, for example, has a dark stripe from the upper lip through the eye and a black or red spot larger than the eye at the base of the tail.', 'Sand patches and reef areas, 0–100 m; feeds by day on small animals in the sand.', 'Common 30 cm TL; max 60 cm TL (P. barberinus)', 'none', '', 'FishBase: https://www.fishbase.se/summary/Parupeneus-barberinus.html ; https://www.fishbase.net.br/Country/CountrySpeciesSummary.php?c_code=608&id=5987'),
  (36, 'Grouper', 'Epinephelus spp.', ARRAY['abo-abo (Visayan)', 'alatan (Tagalog)']::text[], 'Epinephelus coioides, for example, is tan above fading to whitish below, covered in small brownish-orange to reddish-brown spots, with five faint dark bars and 3–4 blackish saddles on the back.', 'Coastal reefs and brackish water over mud and rubble, 1–100 m.', 'Max 120 cm TL; matures at about 41 cm (E. coioides)', 'none', '', 'FishBase: https://www.fishbase.se/summary/Epinephelus-coioides.html ; https://www.fishbase.net.br/Country/CountrySpeciesSummary.php?c_code=608&id=6465'),
  (37, 'Mackerel', 'Rastrelliger kanagurta', ARRAY['alumahan (Cebuano)', 'aloman (Cebuano)']::text[], 'Head longer than the body is deep, with a black spot on the body near the lower edge of the pectoral fin.', 'Schools in coastal bays, harbours and deep lagoons, often in murky plankton-rich water, 20–90 m.', 'Common 25 cm; max 42 cm', 'none', '', 'FishBase: https://www.fishbase.se/summary/Rastrelliger-kanagurta.html ; https://www.fishbase.net.br/Country/CountrySpeciesSummary.php?c_code=608&id=111'),
  (38, 'Parrotfish', 'Scaridae (Scarus spp., Chlorurus spp.)', ARRAY['mol-mol (Cebuano)', 'mulmol (Tagalog)', 'loro (Tagalog)']::text[], 'Jaw teeth fused into a parrot-like beak and large scales. Many change sex, and the brightly coloured terminal-phase males look different from the females.', 'Tropical coral and lagoon reefs, where they scrape algae from dead coral.', 'Common 30 cm TL; max 75 cm TL (Scarus ghobban)', 'none', '', 'FishBase: https://fishbase.org/summary/FamilySummary.php?ID=364 ; https://www.fishbase.se/summary/Scarus-ghobban.html'),
  (39, 'Roundscad', 'Decapterus spp. (D. macrosoma, D. maruadsi)', ARRAY['galunggong (Tagalog, Cebuano)', 'borot (Cebuano)']::text[], 'Slender, elongate scad, metallic blue on the back and silvery below, with a row of bony scutes along the rear lateral line.', 'Schools in open water, 20–214 m (usually 30–70 m).', 'Common 25 cm TL; max 35 cm TL (D. macrosoma)', 'none', '', 'FishBase: https://www.fishbase.se/summary/Decapterus-macrosoma.html'),
  (40, 'Sardines', 'Sardinella spp. (e.g. S. lemuru, S. fimbriata)', ARRAY['tamban (Cebuano, Tagalog)', 'tunsoy (Cebuano, Tagalog)']::text[], 'Small, elongate, nearly cylindrical silvery sardine. S. lemuru has a faint golden spot behind the gill opening, a faint golden line along the side and a black spot on the rear edge of the gill cover.', 'Coastal waters at 15–100 m, in large schools in sheltered bays and lagoons.', 'Common 20 cm SL; max 23 cm SL (S. lemuru)', 'none', '', 'FishBase: https://www.fishbase.se/summary/Sardinella-lemuru.html'),
  (41, 'Siganid', 'Siganus spp. (e.g. S. fuscescens, S. guttatus, S. canaliculatus)', ARRAY['danggit (Cebuano)', 'kitong (Cebuano)', 'samaral (Tagalog)']::text[], 'Rabbitfish with a compressed body and stout, venomous fin spines — handle with care. S. fuscescens is olive-green or brown above and silvery below; S. guttatus is dusky blue with a bright yellow spot near the end of the dorsal fin.', 'Shallow coastal reefs, lagoons, seagrass flats and mangroves, 0–50 m, sometimes brackish water.', 'Common 25 cm TL; max 40 cm TL (S. fuscescens)', 'none', '', 'FishBase: https://www.fishbase.se/summary/Siganus-fuscescens.html ; https://www.fishbase.se/summary/Siganus-guttatus.html'),
  (42, 'Small Tuna', 'Euthynnus affinis, Auxis spp.', ARRAY['tulingan (Tagalog, Cebuano)']::text[], 'Robust, torpedo-shaped tuna with a very slender tail base and a strong keel on each side. Kawakawa is dark blue with stripes on the back and dark spots between the pectoral and pelvic fins.', 'Open coastal waters near shore, 0–200 m, in schools; juveniles enter bays and harbours.', 'Common 60 cm FL; max 100 cm FL (E. affinis)', 'none', '', 'FishBase: https://www.fishbase.se/summary/Euthynnus-affinis.html ; https://www.fishbase.se/summary/Auxis-thazard.html'),
  (43, 'Snapper', 'Lutjanus spp. (e.g. L. argentimaculatus)', ARRAY['maya-maya (Tagalog, Cebuano)', 'mangagat (Cebuano, Tagalog)']::text[], 'Moderately deep-bodied fish, greenish-brown to reddish above and silvery below, with 10 dorsal spines (L. argentimaculatus).', 'Juveniles in mangrove estuaries; adults on coral reefs and deeper offshore water, 1–120 m.', 'Common 80 cm TL; max 150 cm TL (L. argentimaculatus); size varies widely by species', 'none', '', 'FishBase: https://www.fishbase.se/summary/Lutjanus-argentimaculatus.html'),
  (44, 'Threadfin Bream', 'Nemipterus spp. (e.g. N. japonicus)', ARRAY['bisugo (Tagalog, Cebuano)']::text[], 'Bream with very long pectoral fins reaching the start of the anal fin. N. japonicus has 11–12 pale golden-yellow stripes from behind the head to the tail base.', 'Coastal waters over mud or sand, 5–80 m, usually in schools.', 'Common 25 cm TL; max 34 cm TL (N. japonicus)', 'none', '', 'FishBase: https://www.fishbase.se/summary/Nemipterus-japonicus.html')
on conflict (id) do update set common_name = excluded.common_name, scientific_name = excluded.scientific_name,
  local_names = excluded.local_names, description = excluded.description, habitat = excluded.habitat,
  average_size = excluded.average_size, advisory_type = excluded.advisory_type, advisory_text = excluded.advisory_text,
  source = excluded.source, updated_at = now();

-- check: should return 45 rows, ids 0-44
select count(*), min(id), max(id) from species;
