-- Collection members for the membership suite (US3). Run after editorial-catalog-seed.sql. Every extra record is
-- named "<suite> …", so editorial-created-cleanup.sql removes it with its element collections. IDs are
-- md5('editorial:<suite>:<key>'), see EditorialTestSupport#fixtureId(String, String).
CREATE TEMP TABLE editorial_extra ON COMMIT DROP AS
SELECT key, md5('editorial:' || current_setting('editorial.fixture_suite') || ':' || key)::uuid AS id,
       current_setting('editorial.fixture_suite') || ' ' || label AS name,
       current_setting('editorial.fixture_suite') || '-' || publication AS product
FROM (VALUES ('spell-a2', 'Spell A2', 'a'), ('spell-b', 'Spell B', 'b'),
             ('miracle-a2', 'Miracle A2', 'a'), ('miracle-b', 'Miracle B', 'b'),
             ('power-a2', 'Power A2', 'a'), ('power-b', 'Power B', 'b'),
             ('group-a2', 'Group A2', 'a'), ('group-b', 'Group B', 'b'),
             ('perk-a2', 'Perk A2', 'a'), ('perk-in-b', 'Perk in B', 'a'), ('perk-b', 'Perk B', 'b'),
             ('checked', 'Checked spells', 'a')) AS extra(key, label, publication);

INSERT INTO torg_spell (id, name, text) SELECT id, name, 'Member.' FROM editorial_extra WHERE key LIKE 'spell-%';
INSERT INTO torg_spell_products (spell_id, product) SELECT id, product FROM editorial_extra WHERE key LIKE 'spell-%';
INSERT INTO torg_miracle (id, name, text) SELECT id, name, 'Member.' FROM editorial_extra WHERE key LIKE 'miracle-%';
INSERT INTO torg_miracle_products (miracle_id, product)
SELECT id, product FROM editorial_extra WHERE key LIKE 'miracle-%';
INSERT INTO torg_power (id, name, text) SELECT id, name, 'Member.' FROM editorial_extra WHERE key LIKE 'power-%';
INSERT INTO torg_power_products (power_id, product) SELECT id, product FROM editorial_extra WHERE key LIKE 'power-%';

INSERT INTO torg_perk_group (id, name, text) SELECT id, name, 'Group.' FROM editorial_extra WHERE key LIKE 'group-%';
INSERT INTO torg_perk_group_products (group_id, product)
SELECT id, product FROM editorial_extra WHERE key LIKE 'group-%';
-- "Perk in B" is an A perk in the B group; "Perk B" is a hidden B member of the A group of slot 9.
INSERT INTO torg_perk (id, name, contradiction, perk_group, text)
SELECT id, name, false, CASE key WHEN 'perk-in-b' THEN current_setting('editorial.fixture_suite') || '-group-b'
                                 WHEN 'perk-b' THEN current_setting('editorial.fixture_suite') || '-a-group' END,
       'Perk.'
FROM editorial_extra WHERE key LIKE 'perk-%';
INSERT INTO torg_perk_products (perk_id, product) SELECT id, product FROM editorial_extra WHERE key LIKE 'perk-%';

-- Hidden B members of the A lists, after their A members, and a hidden B unlocking perk.
INSERT INTO torg_spell_list_entries (list_id, spell_id, entry_order)
SELECT l.id, m.id, 1 FROM editorial_keys l, editorial_extra m WHERE l.slot = 11 AND m.key = 'spell-b';
INSERT INTO torg_miracle_list_entries (list_id, miracle_id, entry_order)
SELECT l.id, m.id, 1 FROM editorial_keys l, editorial_extra m WHERE l.slot = 13 AND m.key = 'miracle-b';
INSERT INTO torg_power_list_entries (list_id, power_id, entry_order)
SELECT l.id, m.id, 1 FROM editorial_keys l, editorial_extra m WHERE l.slot = 15 AND m.key = 'power-b';
INSERT INTO torg_spell_list_unlocking_perks (list_id, perk_slug)
SELECT id, current_setting('editorial.fixture_suite') || '-perk-b' FROM editorial_keys WHERE slot = 11;

-- A separate A list for rejected selections: one visible and one hidden member.
INSERT INTO torg_spell_list (id, name, text) SELECT id, name, 'Checked.' FROM editorial_extra WHERE key = 'checked';
INSERT INTO torg_spell_list_products (list_id, product) SELECT id, product FROM editorial_extra WHERE key = 'checked';
INSERT INTO torg_spell_list_entries (list_id, spell_id, entry_order)
SELECT l.id, s.id, 0 FROM editorial_extra l, editorial_keys s WHERE l.key = 'checked' AND s.slot = 4;
INSERT INTO torg_spell_list_entries (list_id, spell_id, entry_order)
SELECT l.id, s.id, 1 FROM editorial_extra l, editorial_extra s WHERE l.key = 'checked' AND s.key = 'spell-b';
