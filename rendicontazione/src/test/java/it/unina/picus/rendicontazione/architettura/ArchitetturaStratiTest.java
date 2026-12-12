package it.unina.picus.rendicontazione.architettura;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

/**
 * Le regole di ADR-001 dentro il servizio: dominio senza framework e senza strati esterni, applicazione che usa i
 * dominio e le porte senza conoscere persistenza, client di Utenze e replica, web che passa dall'applicazione, nessun
 * ciclo fra i package.
 */
@Tag("unit")
@DisplayName("Architettura interna del servizio di rendicontazione")
class ArchitetturaStratiTest {

    private static final String RADICE = "it.unina.picus.rendicontazione";
    private static final JavaClasses CLASSI = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(RADICE);

    @Test
    @DisplayName("Il dominio non dipende da Spring, JPA né Hibernate")
    void dominioSenzaFramework() {
        noClasses().that().resideInAPackage(RADICE + ".dominio..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..", "jakarta.persistence..", "org.hibernate..", "io.github.resilience4j..")
                .check(CLASSI);
    }

    @Test
    @DisplayName("Il dominio non dipende dagli altri strati del servizio")
    void dominioSenzaAltriStrati() {
        noClasses().that().resideInAPackage(RADICE + ".dominio..")
                .should().dependOnClassesThat().resideInAnyPackage(RADICE + ".applicazione..",
                        RADICE + ".persistenza..", RADICE + ".web..", RADICE + ".esportazione..",
                        RADICE + ".utenze..", RADICE + ".compilatori..", RADICE + ".infrastruttura..")
                .check(CLASSI);
    }

    @Test
    @DisplayName("L'applicazione non conosce persistenza, client di Utenze, replica né web: usa le porte del dominio")
    void applicazioneSoloPorte() {
        noClasses().that().resideInAPackage(RADICE + ".applicazione..")
                .should().dependOnClassesThat().resideInAnyPackage(RADICE + ".persistenza..", RADICE + ".utenze..",
                        RADICE + ".compilatori..", RADICE + ".web..")
                .check(CLASSI);
    }

    @Test
    @DisplayName("Il web usa applicazione, dominio e comune, mai persistenza, Utenze o replica")
    void webSoloApplicazione() {
        noClasses().that().resideInAPackage(RADICE + ".web..")
                .should().dependOnClassesThat().resideInAnyPackage(RADICE + ".persistenza..", RADICE + ".utenze..",
                        RADICE + ".compilatori..")
                .check(CLASSI);
    }

    @Test
    @DisplayName("Nessuno strato dipende dal web")
    void nessunoDipendeDalWeb() {
        noClasses().that().resideOutsideOfPackage(RADICE + ".web..")
                .should().dependOnClassesThat().resideInAPackage(RADICE + ".web..")
                .check(CLASSI);
    }

    @Test
    @DisplayName("Nessun ciclo fra i package del servizio")
    void senzaCicli() {
        slices().matching(RADICE + ".(*)..").should().beFreeOfCycles().check(CLASSI);
    }
}
