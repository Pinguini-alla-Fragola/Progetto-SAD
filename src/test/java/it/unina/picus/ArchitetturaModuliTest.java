package it.unina.picus;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

/**
 * Confini dell'applicazione previsti da ADR-001: moduli senza cicli che si usano solo tramite la loro {@code api}, e
 * dentro ogni modulo gli strati {@code api}, {@code web} e {@code interno} ({@code dominio}, {@code applicazione},
 * {@code persistenza} e gli adattatori verso l'esterno). Le regole leggono il codice compilato di {@code src/main}.
 */
@DisplayName("Architettura: confini dei moduli e degli strati (ADR-001)")
class ArchitetturaModuliTest {

    private static final String RADICE = "it.unina.picus";
    private static final Pattern MODULO = Pattern.compile("^it\\.unina\\.picus\\.([a-z]+)(\\..*)?$");
    private static final Pattern INTERNO = Pattern.compile("^it\\.unina\\.picus\\.([a-z]+)\\.interno(\\..*)?$");

    private static final JavaClasses CLASSI = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_JARS)
            .importPackages(RADICE);

    @Test
    @DisplayName("I moduli non formano cicli di dipendenze")
    void moduliSenzaCicli() {
        slices().matching(RADICE + ".(*)..").should().beFreeOfCycles().check(CLASSI);
    }

    @Test
    @DisplayName("Il package interno di un modulo è usato solo dal modulo stesso")
    void internoUsatoSoloDalProprioModulo() {
        noClasses().should(dipendereDaInternoDiUnAltroModulo()).check(CLASSI);
    }

    @Test
    @DisplayName("shared non dipende da alcun modulo")
    void sharedIndipendenteDaiModuli() {
        noClasses().that().resideInAPackage(RADICE + ".shared..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        RADICE + ".aggiornamenti..", RADICE + ".catalogo..", RADICE + ".comunicazioni..",
                        RADICE + ".monitoraggio..", RADICE + ".richieste..", RADICE + ".utenze..")
                .check(CLASSI);
    }

    @Test
    @DisplayName("L'api di un modulo non dipende dal suo package interno")
    void apiSenzaInterno() {
        noClasses().that().resideInAPackage("..api..")
                .should().dependOnClassesThat().resideInAPackage("..interno..")
                .check(CLASSI);
    }

    @Test
    @DisplayName("Il dominio non dipende da Spring, JPA, Hibernate né PDFBox")
    void dominioSenzaFramework() {
        noClasses().that().resideInAPackage("..interno.dominio..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..", "jakarta.persistence..", "org.hibernate..", "org.apache.pdfbox..")
                .check(CLASSI);
    }

    @Test
    @DisplayName("Il dominio non dipende dagli strati applicazione e persistenza")
    void dominioSenzaApplicazioneNePersistenza() {
        noClasses().that().resideInAPackage("..interno.dominio..")
                .should().dependOnClassesThat().resideInAnyPackage("..interno.applicazione..", "..interno.persistenza..")
                .check(CLASSI);
    }

    @Test
    @DisplayName("Il web non usa la persistenza né gli adattatori verso servizi esterni")
    void webSenzaPersistenza() {
        noClasses().that().resideInAPackage("..web..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "..interno.persistenza..", "..interno.integrazioni..", "..interno.localizzazione..")
                .check(CLASSI);
    }

    @Test
    @DisplayName("Lo strato interno non dipende dal web")
    void internoSenzaWeb() {
        noClasses().that().resideInAPackage("..interno..")
                .should().dependOnClassesThat().resideInAPackage("..web..")
                .check(CLASSI);
    }

    private static ArchCondition<JavaClass> dipendereDaInternoDiUnAltroModulo() {
        return new ArchCondition<>("dipendere dal package interno di un altro modulo") {
            @Override
            public void check(JavaClass origine, ConditionEvents eventi) {
                Optional<String> moduloOrigine = modulo(origine.getPackageName());
                for (Dependency dipendenza : origine.getDirectDependenciesFromSelf()) {
                    Matcher interno = INTERNO.matcher(dipendenza.getTargetClass().getPackageName());
                    if (interno.matches() && !moduloOrigine.equals(Optional.of(interno.group(1)))) {
                        eventi.add(SimpleConditionEvent.satisfied(dipendenza, dipendenza.getDescription()));
                    }
                }
            }
        };
    }

    private static Optional<String> modulo(String nomePackage) {
        Matcher modulo = MODULO.matcher(nomePackage);
        return modulo.matches() ? Optional.of(modulo.group(1)) : Optional.empty();
    }
}
