package de.paladinsinn.torg.codex.web.admin;

import de.paladinsinn.torg.codex.application.port.out.EditorialCatalogWritePort;
import de.paladinsinn.torg.codex.application.port.out.EditorialIdentityPort;
import de.paladinsinn.torg.codex.domain.catalog.CatalogArea;
import de.paladinsinn.torg.codex.domain.model.PerkGroup;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.context.jdbc.Sql.ExecutionPhase.AFTER_TEST_CLASS;
import static org.springframework.test.context.jdbc.Sql.ExecutionPhase.BEFORE_TEST_CLASS;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Collection membership through the admin browser (T031, US3): one member added and one removed for each of the
 * four collection types, perk moves that check and advance both the old and the new group, persisted unlocking
 * perks, permitted empty lists, rejected duplicate, wrong-category, missing and out-of-scope selections, hidden
 * members that are neither shown nor removed, and real reader views that keep their member order and DRM.
 */
@Sql(scripts = {"/sql/editorial-suite-collections.sql", "/sql/editorial-fixture-keys.sql",
        "/sql/editorial-catalog-seed.sql", "/sql/editorial-resource-seed.sql", "/sql/editorial-collections-seed.sql"},
        executionPhase = BEFORE_TEST_CLASS)
@Sql(scripts = {"/sql/editorial-suite-collections.sql", "/sql/editorial-fixture-keys.sql",
        "/sql/editorial-created-cleanup.sql", "/sql/editorial-resource-cleanup.sql",
        "/sql/editorial-catalog-cleanup.sql"}, executionPhase = AFTER_TEST_CLASS)
@lombok.RequiredArgsConstructor(onConstructor_ = @Autowired)
class EditorialCollectionIT extends EditorialTestSupport {
    private static final String SUITE = "collections";
    private static final String A = SUITE + "-a";
    private static final String B = SUITE + "-b";
    private static final String BASE = "/admin/catalog/";
    private static final String UNAVAILABLE =
            "A selected record does not exist or cannot be changed within your editorial scope.";
    private static final Pattern REVISION = Pattern.compile("name=\"revision\" value=\"([^\"]+)\"");
    private static final RequestPostProcessor A_OWNER = owner("collections-a-owner", A);
    private static final RequestPostProcessor B_OWNER = owner("collections-b-owner", B);
    private static final RequestPostProcessor BOTH = owner("collections-both-owner", A, B);

    private final WebApplicationContext context;
    private final TransactionTemplate transactions;
    private final EntityManager entities;
    private final EditorialCatalogWritePort writer;
    private final EditorialIdentityPort identities;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        grantBrowserPermissions(resourceId(SUITE, 1), resourceId(SUITE, 2));
    }

    private static UUID slot(int slot) {
        return fixtureId(SUITE, slot);
    }

    private static UUID extra(String key) {
        return fixtureId(SUITE, key);
    }

    private static RequestPostProcessor owner(String name, String... codexIds) {
        return user(name).authorities(Arrays.stream(codexIds).map(id -> new SimpleGrantedAuthority("ROLE_" + id)).toList());
    }

    private MockHttpSession aOnly(String subject) throws Exception {
        return browserLogin(mvc, subject, List.of(editorRole(A)));
    }

    private MockHttpSession aAndB(String subject) throws Exception {
        return browserLogin(mvc, subject, List.of(editorRole(A), editorRole(B)));
    }

    @Test
    void eachCollectionTypeAddsAndRemovesOneMemberWithoutTouchingHiddenMembersOrReaders() throws Exception {
        var editor = aOnly("collections-a-members");
        var group = open(editor, "groups", slot(9));
        assertThat(group.getContentAsString()).contains("Editorial perk").contains("relation-perks-remove-" + slot(10))
                .contains("relation-perks-add-" + extra("perk-a2")).doesNotContain(extra("perk-b").toString())
                .doesNotContain("collections Perk B").doesNotContain(extra("perk-in-b").toString());
        assertThat(save(editor, "groups", slot(9), revision(group), "relationships.perks.add", extra("perk-a2").toString(),
                "relationships.perks.remove", slot(10).toString()).getStatus()).isEqualTo(303);
        assertThat(perkGroup(extra("perk-a2"))).isEqualTo(A + "-group");
        assertThat(perkGroup(slot(10))).isNull();
        assertThat(perkGroup(extra("perk-b"))).isEqualTo(A + "-group");
        assertThat(products("torg_perk_products", "perk_id", slot(10))).containsExactly(A);
        assertThat(open(editor, "groups", slot(9)).getContentAsString()).contains("collections Perk A2")
                .doesNotContain("collections Perk B");

        var cases = List.of(
                new Collection("spell-lists", 11, "spells", "torg_spell_list_entries", "spell_id", 4, "spell"),
                new Collection("miracle-lists", 13, "miracles", "torg_miracle_list_entries", "miracle_id", 12, "miracle"),
                new Collection("power-lists", 15, "powers", "torg_power_list_entries", "power_id", 14, "power"));
        for (Collection list : cases) {
            var page = open(editor, list.area(), slot(list.slot()));
            assertThat(page.getContentAsString()).as(list.area())
                    .doesNotContain(extra(list.prefix() + "-b").toString()).doesNotContain("collections " + label(list) + " B");
            var saved = save(editor, list.area(), slot(list.slot()), revision(page),
                    "relationships." + list.field() + ".add", extra(list.prefix() + "-a2").toString(),
                    "relationships." + list.field() + ".remove", slot(list.member()).toString());
            assertThat(saved.getStatus()).as(list.area()).isEqualTo(303);
            assertThat(members(list.table(), list.column(), slot(list.slot()))).as(list.area())
                    .containsExactly(extra(list.prefix() + "-b"), extra(list.prefix() + "-a2"));
            assertThat(open(editor, list.area(), slot(list.slot())).getContentAsString()).as(list.area())
                    .contains("collections " + label(list) + " A2").doesNotContain(extra(list.prefix() + "-b").toString());
            assertThat(count("torg_" + list.prefix(), slot(list.member()))).as("removed member still exists").isEqualTo(1);
        }

        var forA = reader("/spell-lists/editorial-spells", A_OWNER);
        assertThat(forA.getStatus()).isEqualTo(200);
        assertThat(forA.getContentAsString()).contains("collections Spell A2").doesNotContain("collections Spell B")
                .doesNotContain("Editorial spell 4");
        String both = reader("/spell-lists/editorial-spells", BOTH).getContentAsString();
        assertThat(both.indexOf("collections Spell B")).isPositive().isLessThan(both.indexOf("collections Spell A2"));
        assertThat(reader("/spell-lists/editorial-spells", B_OWNER).getContentAsString())
                .doesNotContain("collections Spell B");
        assertThat(reader("/miracle-lists/editorial-miracles", A_OWNER).getContentAsString())
                .contains("collections Miracle A2").doesNotContain("collections Miracle B");
        assertThat(reader("/power-lists/editorial-powers", A_OWNER).getContentAsString())
                .contains("collections Power A2").doesNotContain("collections Power B");
        var groupForA = reader("/groups/" + A + "-group", A_OWNER).getContentAsString();
        assertThat(groupForA).contains("collections Perk A2").doesNotContain("collections Perk B")
                .doesNotContain("Editorial perk");
        assertThat(reader("/groups/" + A + "-group", BOTH).getContentAsString()).contains("collections Perk A2")
                .contains("collections Perk B");
    }

    @Test
    void perkMovesCheckAndAdvanceTheOldAndTheNewGroup() throws Exception {
        UUID perk = extra("perk-in-b");
        UUID target = extra("group-a2");
        UUID previous = extra("group-b");
        long perkRevision = revision("torg_perk", perk);
        long targetRevision = revision("torg_perk_group", target);
        long previousRevision = revision("torg_perk_group", previous);

        var scoped = aOnly("collections-a-mover");
        var offered = open(scoped, "groups", target);
        assertThat(offered.getContentAsString()).doesNotContain(perk.toString()).doesNotContain("collections Group B");
        var denied = save(scoped, "groups", target, revision(offered), "relationships.perks.add", perk.toString());
        assertThat(denied.getStatus()).isEqualTo(422);
        assertThat(denied.getContentAsString()).contains(UNAVAILABLE).doesNotContain("collections Group B")
                .doesNotContain(SUITE + "-group-b");
        assertThat(perkGroup(perk)).isEqualTo(SUITE + "-group-b");
        assertThat(List.of(revision("torg_perk", perk), revision("torg_perk_group", target),
                revision("torg_perk_group", previous))).containsExactly(perkRevision, targetRevision, previousRevision);

        var both = aAndB("collections-a-b-mover");
        String staleGroup = revision(open(both, "groups", previous));
        var moving = open(both, "groups", target);
        assertThat(moving.getContentAsString()).contains(perk.toString());
        assertThat(save(both, "groups", target, revision(moving), "relationships.perks.add", perk.toString())
                .getStatus()).isEqualTo(303);
        assertThat(perkGroup(perk)).isEqualTo(SUITE + "-group-a2");
        assertThat(products("torg_perk_products", "perk_id", perk)).containsExactly(A);
        assertThat(List.of(revision("torg_perk", perk), revision("torg_perk_group", target),
                revision("torg_perk_group", previous)))
                .containsExactly(perkRevision + 1, targetRevision + 1, previousRevision + 1);
        assertThat(auditActions(perk)).containsExactly("relate");
        assertThat(auditActions(previous)).containsExactly("relate");
        assertThat(auditActions(target)).containsExactly("update");

        var stale = save(both, "groups", previous, staleGroup, "values.text", "Overwritten.");
        assertThat(stale.getStatus()).isEqualTo(412);
        assertThat(text("torg_perk_group", previous)).isEqualTo("Group.");
        assertThat(perkGroup(perk)).isEqualTo(SUITE + "-group-a2");

        assertThat(reader("/groups/" + SUITE + "-group-a2", A_OWNER).getContentAsString()).contains("collections Perk in B");
        assertThat(reader("/groups/" + SUITE + "-group-b", BOTH).getContentAsString()).doesNotContain("collections Perk in B");
    }

    @Test
    void unlockingPerksPersistAndHiddenOnesAreRetained() throws Exception {
        var editor = aOnly("collections-a-unlocking");
        var page = open(editor, "spell-lists", slot(11));
        assertThat(page.getContentAsString()).doesNotContain(extra("perk-b").toString())
                .doesNotContain("collections Perk B");
        assertThat(save(editor, "spell-lists", slot(11), revision(page), "relationships.unlockingPerks.add",
                extra("perk-a2").toString()).getStatus()).isEqualTo(303);
        assertThat(unlocking(slot(11))).containsExactlyInAnyOrder(SUITE + "-perk-b", SUITE + "-perk-a2");
        var reopened = open(editor, "spell-lists", slot(11));
        assertThat(reopened.getContentAsString()).contains("collections Perk A2").doesNotContain(extra("perk-b").toString());
        assertThat(reader("/spell-lists/editorial-spells", A_OWNER).getContentAsString()).contains("Collections Perk A2");

        assertThat(save(editor, "spell-lists", slot(11), revision(reopened), "relationships.unlockingPerks.remove",
                extra("perk-a2").toString()).getStatus()).isEqualTo(303);
        assertThat(unlocking(slot(11))).containsExactly(SUITE + "-perk-b");
    }

    @Test
    void emptyListsAreAllowedAndUnrelatedEditsKeepHiddenMembers() throws Exception {
        var editor = aOnly("collections-a-empty");
        var created = post(editor, BASE + "power-lists", "values.name", "collections Empty powers",
                "values.publications", A, "relationships.powers.add", extra("power-a2").toString());
        assertThat(created.getStatus()).isEqualTo(303);
        UUID list = UUID.fromString(created.getRedirectedUrl().replaceAll("^.*/([0-9a-f-]{36})\\?saved=1$", "$1"));
        assertThat(members("torg_power_list_entries", "power_id", list)).containsExactly(extra("power-a2"));
        assertThat(save(editor, "power-lists", list, revision(open(editor, "power-lists", list)),
                "relationships.powers.remove", extra("power-a2").toString()).getStatus()).isEqualTo(303);
        assertThat(members("torg_power_list_entries", "power_id", list)).isEmpty();
        assertThat(count("torg_power", extra("power-a2"))).isEqualTo(1);

        var unrelated = save(editor, "miracle-lists", slot(13), revision(open(editor, "miracle-lists", slot(13))),
                "values.notes", "Edited notes.");
        assertThat(unrelated.getStatus()).isEqualTo(303);
        assertThat(members("torg_miracle_list_entries", "miracle_id", slot(13))).contains(extra("miracle-b"));
    }

    @Test
    void invalidSelectionsAreRejectedSafelyAndLeaveTheMembershipIntact() throws Exception {
        var editor = aOnly("collections-a-invalid");
        UUID list = extra("checked");
        List<UUID> before = members("torg_spell_list_entries", "spell_id", list);
        assertThat(before).containsExactly(slot(4), extra("spell-b"));
        long revision = revision("torg_spell_list", list);
        String form = revision(open(editor, "spell-lists", list));

        var duplicate = save(editor, "spell-lists", list, form, "relationships.spells.add", slot(4).toString());
        assertThat(duplicate.getStatus()).isEqualTo(422);
        assertThat(duplicate.getContentAsString()).contains("already a member");
        var notMember = save(editor, "spell-lists", list, form, "relationships.spells.remove", extra("spell-a2").toString());
        assertThat(notMember.getStatus()).isEqualTo(422);
        assertThat(notMember.getContentAsString()).contains("not a member");

        var missing = save(editor, "spell-lists", list, form, "relationships.spells.add", UUID.randomUUID().toString());
        var wrongCategory = save(editor, "spell-lists", list, form, "relationships.spells.add", slot(12).toString());
        var outOfScope = save(editor, "spell-lists", list, form, "relationships.spells.add", extra("spell-b").toString());
        var hiddenRemoval = save(editor, "spell-lists", list, form, "relationships.spells.remove",
                extra("spell-b").toString());
        for (var rejected : List.of(missing, wrongCategory, outOfScope, hiddenRemoval)) {
            assertThat(rejected.getStatus()).isEqualTo(422);
            assertThat(rejected.getContentAsString()).doesNotContain("collections Spell B")
                    .doesNotContain(extra("spell-b").toString()).doesNotContain("Editorial miracle");
        }
        assertThat(issues(missing)).containsExactly("spells: " + UNAVAILABLE).isEqualTo(issues(wrongCategory))
                .isEqualTo(issues(outOfScope)).isEqualTo(issues(hiddenRemoval));

        var partial = save(editor, "spell-lists", list, form, "relationships.spells.add", extra("spell-a2").toString(),
                "relationships.spells.add", UUID.randomUUID().toString());
        assertThat(partial.getStatus()).isEqualTo(422);
        assertThat(issues(partial)).containsExactly("spells: " + UNAVAILABLE);
        var contradictory = save(editor, "spell-lists", list, form, "relationships.spells.add", slot(4).toString(),
                "relationships.spells.remove", slot(4).toString());
        assertThat(contradictory.getStatus()).isEqualTo(422);
        assertThat(contradictory.getContentAsString()).contains("added and removed in the same change");
        assertThat(members("torg_spell_list_entries", "spell_id", list)).isEqualTo(before);
        assertThat(revision("torg_spell_list", list)).isEqualTo(revision);
        assertThat(count("torg_spell", extra("spell-b"))).isEqualTo(1);
    }

    @Test
    void aRelatedRecordConflictRollsBackEveryChangeOfTheSave() throws Exception {
        aAndB("collections-guard");
        UUID actor = identities.resolveActive(issuer(), "collections-guard", null).orElseThrow();
        UUID group = extra("group-a2");
        UUID perk = extra("perk-a2");
        long groupRevision = revision("torg_perk_group", group);
        long perkRevision = revision("torg_perk", perk);
        String perkGroup = perkGroup(perk);
        int audits = auditActions(group).size();
        var proposed = new PerkGroup(group, "collections Group A2", null, Set.of(A), "Conflicting text.", null, null);
        var relations = new EditorialCatalogWritePort.Relations(
                Map.of("perks", new EditorialCatalogWritePort.Membership(List.of(perk), Set.of())),
                List.of(new EditorialCatalogWritePort.Guard(CatalogArea.PERK, perk, perkRevision + 1)));

        assertThatThrownBy(() -> writer.update(CatalogArea.PERK_GROUP, proposed, groupRevision, relations, actor))
                .isInstanceOf(EditorialCatalogWritePort.RelatedConflictException.class);
        assertThat(revision("torg_perk_group", group)).isEqualTo(groupRevision);
        assertThat(revision("torg_perk", perk)).isEqualTo(perkRevision);
        assertThat(text("torg_perk_group", group)).isEqualTo("Group.");
        assertThat(perkGroup(perk)).isEqualTo(perkGroup);
        assertThat(auditActions(group)).hasSize(audits);
    }

    /**
     * A named list of the membership matrix.
     * @param area admin area
     * @param slot fixture slot of the list
     * @param field relationship field
     * @param table member table
     * @param column member column
     * @param member fixture slot of the visible member that is removed
     * @param prefix member key prefix of the extra records
     */
    private record Collection(String area, int slot, String field, String table, String column, int member,
                              String prefix) {
    }

    private static String label(Collection list) {
        return Character.toUpperCase(list.prefix().charAt(0)) + list.prefix().substring(1);
    }

    private MockHttpServletResponse open(MockHttpSession session, String area, UUID id) throws Exception {
        var response = mvc.perform(get(BASE + area + "/" + id).session(session)).andReturn().getResponse();
        assertThat(response.getStatus()).as("open %s/%s", area, id).isEqualTo(200);
        return response;
    }

    private MockHttpServletResponse save(MockHttpSession session, String area, UUID id, String revision,
                                         String... params) throws Exception {
        String[] all = Arrays.copyOf(params, params.length + 2);
        all[params.length] = "revision";
        all[params.length + 1] = revision;
        return post(session, BASE + area + "/" + id, all);
    }

    private MockHttpServletResponse post(MockHttpSession session, String path, String... params) throws Exception {
        var request = MockMvcRequestBuilders.post(path).session(session).with(csrf());
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mvc.perform(request).andReturn().getResponse();
    }

    private MockHttpServletResponse reader(String path, RequestPostProcessor caller) throws Exception {
        return mvc.perform(get(path).with(caller)).andReturn().getResponse();
    }

    private static String revision(MockHttpServletResponse page) throws Exception {
        var matcher = REVISION.matcher(page.getContentAsString());
        assertThat(matcher.find()).as("revision field").isTrue();
        return matcher.group(1);
    }

    private static List<String> issues(MockHttpServletResponse page) throws Exception {
        return Pattern.compile("<li>([^<]*)</li>").matcher(page.getContentAsString()).results()
                .map(result -> result.group(1)).toList();
    }

    @SuppressWarnings("unchecked")
    private List<UUID> members(String table, String column, UUID list) {
        return transactions.execute(tx -> entities.createNativeQuery("SELECT " + column + " FROM " + table
                + " WHERE list_id = :id ORDER BY entry_order", UUID.class).setParameter("id", list).getResultList());
    }

    @SuppressWarnings("unchecked")
    private List<String> unlocking(UUID list) {
        return transactions.execute(tx -> entities.createNativeQuery(
                "SELECT perk_slug FROM torg_spell_list_unlocking_perks WHERE list_id = :id", String.class)
                .setParameter("id", list).getResultList());
    }

    @SuppressWarnings("unchecked")
    private List<String> products(String table, String column, UUID id) {
        return transactions.execute(tx -> entities.createNativeQuery("SELECT product FROM " + table + " WHERE "
                + column + " = :id", String.class).setParameter("id", id).getResultList());
    }

    @SuppressWarnings("unchecked")
    private List<String> auditActions(UUID target) {
        return transactions.execute(tx -> entities.createNativeQuery(
                "SELECT action FROM torg_editorial_audit WHERE target_id = :id ORDER BY id", String.class)
                .setParameter("id", target).getResultList());
    }

    private String perkGroup(UUID perk) {
        return transactions.execute(tx -> (String) entities.createNativeQuery(
                "SELECT perk_group FROM torg_perk WHERE id = :id", String.class).setParameter("id", perk).getSingleResult());
    }

    private String text(String table, UUID id) {
        return transactions.execute(tx -> (String) entities.createNativeQuery("SELECT text FROM " + table
                + " WHERE id = :id", String.class).setParameter("id", id).getSingleResult());
    }

    private long revision(String table, UUID id) {
        return transactions.execute(tx -> ((Number) entities.createNativeQuery("SELECT editorial_revision FROM " + table
                + " WHERE id = :id").setParameter("id", id).getSingleResult()).longValue());
    }

    private long count(String table, UUID id) {
        return transactions.execute(tx -> ((Number) entities.createNativeQuery("SELECT count(*) FROM " + table
                + " WHERE id = :id").setParameter("id", id).getSingleResult()).longValue());
    }
}
