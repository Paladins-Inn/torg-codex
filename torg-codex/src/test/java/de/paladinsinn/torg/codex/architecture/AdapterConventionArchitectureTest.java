/*
 * Copyright (c) 2026.  Roland T. Lichti <rlichti@kaiserpfalz-edv.de>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * ERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * You may contact me via email rlichti@kaiserpfalz-edv.de or via mail
 *
 * Kaiserpfalz EDV-Service
 * Roland T. Lichti
 * Darmstädter Str. 12
 * 64625 Bensheim
 * GERMANY
 */

package de.paladinsinn.torg.codex.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import org.junit.jupiter.api.Test;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdapterConventionArchitectureTest {

    /** The 17 catalog-area REST controllers rewired in Phase 4d (T099-T115). */
    private static final List<String> CATALOG_CONTROLLER_SIMPLE_NAMES = List.of(
            "ArticleController", "CosmController", "ItemController", "MiracleController",
            "MiracleListController", "PerkController", "PerkGroupController", "PowerController",
            "PowerListController", "PublicationController", "RaceController", "ShardController",
            "SpellController", "SpellListController", "TagController", "ThreatController",
            "VehicleController");

    @Test
    void restControllersRemainInApiControllerPackage() {
        ArchitectureTestSupport.assertNoUnfrozenViolations(classes()
                .that().areAnnotatedWith(RestController.class)
                .should().resideInAnyPackage("de.paladinsinn.torg.codex.api.controller..",
                        "de.paladinsinn.torg.codex.api.admin..")
                .as("@RestController classes must live under api.controller or the editorial api.admin (W1)"));
    }

    @Test
    void webUiControllersResideInWebSurfacePackages() {
        ArchitectureTestSupport.assertNoUnfrozenViolations(classes()
                .that().areAnnotatedWith(Controller.class)
                .and().areNotAnnotatedWith(RestController.class)
                .should().resideInAnyPackage(
                        "de.paladinsinn.torg.codex.web.codex..",
                        "de.paladinsinn.torg.codex.web.admin..")
                .as("MVC @Controller classes must live under web.codex or web.admin (W1)")
                .allowEmptyShould(true));
    }

    @Test
    void outboundAdaptersRemainInDataAdapterOutPackages() {
        ArchitectureTestSupport.assertNoUnfrozenViolations(classes()
                .that().haveSimpleNameEndingWith("Adapter")
                .and().resideInAnyPackage("de.paladinsinn.torg.codex.data..")
                .should().resideInAnyPackage("de.paladinsinn.torg.codex.data.adapter.out..")
                .as("Persistence, HTTP, and event adapters must live under data.adapter.out"));
    }

    @Test
    void driveThruRpgOutboundAdapterLivesUnderDriveThruAdapterOutHttp() {
        JavaClasses imported = ArchitectureTestSupport.IMPORTED_CLASSES;
        boolean found = imported.stream().anyMatch(clazz ->
                clazz.getSimpleName().equals("DriveThruRpgProductAdapter")
                        && clazz.getPackageName().equals(
                                "de.paladinsinn.drivethru.adapter.out.http"));
        assertTrue(found,
                "DriveThruRpgProductAdapter must exist under drivethru.adapter.out.http "
                        + "as the outbound HTTP adapter for the DriveThruRPG product catalog");
    }

    @Test
    void domainEventBridgeOutboundAdapterLivesUnderDriveThruAdapterOutEvent() {
        JavaClasses imported = ArchitectureTestSupport.IMPORTED_CLASSES;
        boolean found = imported.stream().anyMatch(clazz ->
                clazz.getSimpleName().equals("SpringDomainEventPublisherAdapter")
                        && clazz.getPackageName().equals(
                                "de.paladinsinn.drivethru.adapter.out.event"));
        assertTrue(found,
                "SpringDomainEventPublisherAdapter must exist under drivethru.adapter.out.event "
                        + "as the outbound bridge from torg-codex-domain events to Spring's "
                        + "ApplicationEventPublisher");
    }

    @Test
    void everyCatalogAreaControllerIntroducedInPhase4dExistsUnderApiController() {
        JavaClasses imported = ArchitectureTestSupport.IMPORTED_CLASSES;
        List<String> missing = CATALOG_CONTROLLER_SIMPLE_NAMES.stream()
                .filter(name -> imported.stream().noneMatch(clazz ->
                        clazz.getSimpleName().equals(name)
                                && clazz.getPackageName().equals(
                                        "de.paladinsinn.torg.codex.api.controller")))
                .toList();
        assertTrue(missing.isEmpty(),
                "Missing (or misplaced) Phase 4d catalog-area controllers under "
                        + "api.controller: " + missing);
    }

    @Test
    void sharedNotificationWebPackageContainsNoSpringControllers() {
        ArchitectureTestSupport.assertNoUnfrozenViolations(noClasses()
                .that().resideInAnyPackage("de.paladinsinn.torg.codex.web.notification..")
                .should().beAnnotatedWith(Controller.class)
                .orShould().beAnnotatedWith(RestController.class)
                .as("Shared web.notification package must contain non-controller support/presentation types only")
                .allowEmptyShould(true));
    }
}
