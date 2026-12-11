package it.unina.picus.rendicontazione;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import org.junit.jupiter.api.DisplayName;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Confini di base del servizio: nessuna dipendenza dal codice di PICUS (il servizio si costruisce da solo) e
 * l'infrastruttura non conosce i package delle funzioni.
 */
@AnalyzeClasses(packages = "it.unina.picus.rendicontazione", importOptions = ImportOption.DoNotIncludeTests.class)
@DisplayName("Architettura del servizio di rendicontazione")
class ArchitetturaServizioTest {

    @ArchTest
    static final ArchRule nessunaClasseDiPicus = noClasses()
        .should().dependOnClassesThat(resideInAPackage("it.unina.picus..")
            .and(resideOutsideOfPackage("it.unina.picus.rendicontazione..")))
        .because("il servizio comunica con PICUS solo via HTTP e broker, mai con classi condivise");

    @ArchTest
    static final ArchRule infrastrutturaSenzaFunzioni = noClasses()
        .that().resideInAPackage("it.unina.picus.rendicontazione.infrastruttura..")
        .should().dependOnClassesThat().resideInAnyPackage(
            "it.unina.picus.rendicontazione.dominio..", "it.unina.picus.rendicontazione.applicazione..",
            "it.unina.picus.rendicontazione.persistenza..", "it.unina.picus.rendicontazione.esportazione..",
            "it.unina.picus.rendicontazione.web..", "it.unina.picus.rendicontazione.compilatori..",
            "it.unina.picus.rendicontazione.utenze..")
        .because("outbox, sicurezza e broker servono tutte le funzioni senza dipendere da nessuna");

    @ArchTest
    static final ArchRule comuneSenzaInfrastruttura = noClasses()
        .that().resideInAPackage("it.unina.picus.rendicontazione.comune..")
        .should().dependOnClassesThat().resideInAPackage("it.unina.picus.rendicontazione.infrastruttura..")
        .because("i tipi comuni stanno sotto l'infrastruttura, non sopra");
}
