package it.unina.picus.richieste;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

/**
 * Confini interni del modulo richieste: invio, annullamento e proposte passano dall'oscuramento e l'applicazione non
 * scrive SQL.
 */
@Tag("unit")
@DisplayName("Architettura: confini interni del modulo richieste")
class ConfiniRichiesteTest {

    private static final String APPLICAZIONE = "it.unina.picus.richieste.interno.applicazione";

    private static final JavaClasses CLASSI = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_JARS)
            .importPackages("it.unina.picus");

    @Test
    @DisplayName("Solo l'invio con oscuramento usa il servizio che registra le richieste")
    void soloLOscuramentoRegistraLeRichieste() {
        noClasses().that().doNotHaveFullyQualifiedName(APPLICAZIONE + ".InvioConOscuramento")
                .and().doNotHaveFullyQualifiedName(APPLICAZIONE + ".ServizioInvioRichieste")
                .should().dependOnClassesThat().haveFullyQualifiedName(APPLICAZIONE + ".ServizioInvioRichieste")
                .because("una descrizione registrata senza InvioConOscuramento salterebbe l'oscuramento (SEC-108)")
                .check(CLASSI);
    }

    @Test
    @DisplayName("Solo l'annullamento con oscuramento usa il servizio che annulla")
    void soloLOscuramentoAnnullaLeRichieste() {
        noClasses().that().doNotHaveFullyQualifiedName(APPLICAZIONE + ".AnnullamentoConOscuramento")
                .and().doNotHaveFullyQualifiedName(APPLICAZIONE + ".ServizioAnnullamentoRichieste")
                .should().dependOnClassesThat().haveFullyQualifiedName(APPLICAZIONE + ".ServizioAnnullamentoRichieste")
                .because("un motivo registrato senza AnnullamentoConOscuramento salterebbe l'oscuramento")
                .check(CLASSI);
    }

    @Test
    @DisplayName("Solo le proposte con oscuramento usano il servizio che registra le proposte")
    void soloLOscuramentoRegistraLeProposte() {
        noClasses().that().doNotHaveFullyQualifiedName(APPLICAZIONE + ".ProposteConOscuramento")
                .and().doNotHaveFullyQualifiedName(APPLICAZIONE + ".ServizioProposteAppuntamento")
                .should().dependOnClassesThat().haveFullyQualifiedName(APPLICAZIONE + ".ServizioProposteAppuntamento")
                .because("preferenze registrate senza ProposteConOscuramento salterebbero l'oscuramento")
                .check(CLASSI);
    }

    @Test
    @DisplayName("L'applicazione delle richieste non usa JDBC: le query stanno nella persistenza")
    void applicazioneSenzaJdbc() {
        noClasses().that().resideInAPackage(APPLICAZIONE + "..")
                .should().dependOnClassesThat().resideInAPackage("org.springframework.jdbc..")
                .because("il SQL della coda di annullamento è in CodaAnnullamentiJdbc (REF-101)")
                .check(CLASSI);
    }
}
