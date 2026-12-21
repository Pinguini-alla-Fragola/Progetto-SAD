package it.unina.picus;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import com.tngtech.archunit.library.freeze.FreezingArchRule;

/**
 * Confini dell'applicazione previsti da ADR-001: moduli senza cicli che si usano solo tramite la loro {@code api}, e
 * dentro ogni modulo gli strati {@code api}, {@code web} e {@code interno} ({@code dominio}, {@code applicazione},
 * {@code persistenza} e gli adattatori verso l'esterno). Le regole leggono il codice compilato di {@code src/main} e
 * valgono per ogni modulo, anche per quelli aggiunti dopo: nessun elenco fisso di moduli o di adattatori.
 *
 * <p>Le dipendenze già presenti dallo strato applicazione alla persistenza (solo in utenze) sono congelate nello store
 * di {@code src/test/resources/archunit-store}: falliscono solo quelle nuove.</p>
 */
@Tag("unit")
@DisplayName("Architettura: confini dei moduli e degli strati (ADR-001)")
class ArchitetturaModuliTest {

    private static final String RADICE = "it.unina.picus";
    private static final Pattern MODULO = Pattern.compile("^it\\.unina\\.picus\\.([a-z]+)(\\..*)?$");
    private static final Pattern INTERNO =
            Pattern.compile("^it\\.unina\\.picus\\.([a-z]+)\\.interno(?:\\.([a-z]+))?(\\..*)?$");
    private static final String SHARED = "shared";
    /** Gli strati del proprio interno che il web può usare: i casi d'uso e i concetti del dominio. */
    private static final Set<String> INTERNO_PER_IL_WEB = Set.of("applicazione", "dominio");
    /** Percorsi delle API nei sorgenti di shared: ammessi solo quelli tecnici di accesso e uscita. */
    private static final Pattern PERCORSO_API = Pattern.compile("\"/api/(?!auth/)[a-z][^\"]*\"");

    private static final JavaClasses CLASSI = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_JARS)
            .importPackages(RADICE);

    @Test
    @DisplayName("I moduli non formano cicli di dipendenze")
    void moduliSenzaCicli() {
        slices().matching(RADICE + ".(*)..").should().beFreeOfCycles().check(CLASSI);
    }

    /** Gli strati dentro {@code interno} restano fuori: in utenze applicazione e persistenza dipendono l'una dall'altra. */
    @Test
    @DisplayName("Gli strati api, web e interno dei moduli non formano cicli di dipendenze")
    void stratiDeiModuliSenzaCicli() {
        slices().matching(RADICE + ".(*).(*)..").should().beFreeOfCycles().check(CLASSI);
    }

    @Test
    @DisplayName("Un modulo usa un altro modulo solo tramite la sua api")
    void altriModuliSoloTramiteApi() {
        noClasses().should(dipendereDaUnAltroModuloFuoriDallaSuaApi()).check(CLASSI);
    }

    @Test
    @DisplayName("shared non dipende da alcun modulo né dall'applicazione")
    void sharedIndipendenteDaiModuli() {
        noClasses().that().resideInAPackage(RADICE + ".shared..")
                .should(dipendereDaCodiceDelProgettoFuoriDaShared()).check(CLASSI);
    }

    @Test
    @DisplayName("shared.operazioni, il kernel condiviso del registro, non dipende dal resto del progetto")
    void operazioniSenzaAltroCodiceDelProgetto() {
        classes().that().resideInAPackage(RADICE + ".shared.operazioni..")
                .should().onlyDependOnClassesThat().resideInAnyPackage(
                        RADICE + ".shared.operazioni..", "java..", "jakarta.servlet..", "org.springframework..")
                .check(CLASSI);
    }

    @Test
    @DisplayName("SecurityConfig e il resto di shared non conoscono i percorsi delle API dei moduli")
    void sharedSenzaPercorsiDeiModuli() throws IOException {
        Path sorgenti = Path.of("src/main/java/it/unina/picus/shared");
        try (Stream<Path> file = Files.walk(sorgenti)) {
            List<String> trovati = file.filter(f -> f.toString().endsWith(".java"))
                    .flatMap(ArchitetturaModuliTest::percorsiApi).toList();
            assertThat(trovati).isEmpty();
        }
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
                .should().dependOnClassesThat()
                .resideInAnyPackage("..interno.applicazione..", "..interno.persistenza..")
                .check(CLASSI);
    }

    @Test
    @DisplayName("Il web usa del proprio interno solo applicazione e dominio")
    void webSoloApplicazioneEDominio() {
        noClasses().that().resideInAPackage("..web..")
                .should(dipendereDaUnoStratoInternoNonAmmessoPerIlWeb()).check(CLASSI);
    }

    @Test
    @DisplayName("Lo strato applicazione non aggiunge dipendenze dalla persistenza (quelle di utenze sono congelate)")
    void applicazioneSenzaNuovaPersistenza() {
        FreezingArchRule.freeze(noClasses().that().resideInAPackage("..interno.applicazione..")
                        .should().dependOnClassesThat().resideInAPackage("..interno.persistenza.."))
                .check(CLASSI);
    }

    @Test
    @DisplayName("Lo strato interno non dipende dal web")
    void internoSenzaWeb() {
        noClasses().that().resideInAPackage("..interno..")
                .should().dependOnClassesThat().resideInAPackage("..web..")
                .check(CLASSI);
    }

    private static ArchCondition<JavaClass> dipendereDaUnAltroModuloFuoriDallaSuaApi() {
        return new ArchCondition<>("dipendere da un altro modulo fuori dalla sua api") {
            @Override
            public void check(JavaClass origine, ConditionEvents eventi) {
                Optional<String> moduloOrigine = modulo(origine.getPackageName());
                for (Dependency dipendenza : origine.getDirectDependenciesFromSelf()) {
                    String destinazione = dipendenza.getTargetClass().getPackageName();
                    Optional<String> moduloDestinazione = modulo(destinazione);
                    boolean altroModulo = moduloDestinazione.isPresent()
                            && !moduloDestinazione.equals(moduloOrigine) && !moduloDestinazione.get().equals(SHARED);
                    String api = RADICE + "." + moduloDestinazione.orElse("") + ".api";
                    if (altroModulo && !(destinazione.equals(api) || destinazione.startsWith(api + "."))) {
                        eventi.add(SimpleConditionEvent.satisfied(dipendenza, dipendenza.getDescription()));
                    }
                }
            }
        };
    }

    private static ArchCondition<JavaClass> dipendereDaCodiceDelProgettoFuoriDaShared() {
        return new ArchCondition<>("dipendere da codice del progetto fuori da shared") {
            @Override
            public void check(JavaClass origine, ConditionEvents eventi) {
                for (Dependency dipendenza : origine.getDirectDependenciesFromSelf()) {
                    String destinazione = dipendenza.getTargetClass().getPackageName();
                    boolean progetto = destinazione.equals(RADICE) || destinazione.startsWith(RADICE + ".");
                    if (progetto && !modulo(destinazione).equals(Optional.of(SHARED))) {
                        eventi.add(SimpleConditionEvent.satisfied(dipendenza, dipendenza.getDescription()));
                    }
                }
            }
        };
    }

    private static ArchCondition<JavaClass> dipendereDaUnoStratoInternoNonAmmessoPerIlWeb() {
        return new ArchCondition<>("dipendere da uno strato interno diverso da applicazione e dominio") {
            @Override
            public void check(JavaClass origine, ConditionEvents eventi) {
                for (Dependency dipendenza : origine.getDirectDependenciesFromSelf()) {
                    Matcher interno = INTERNO.matcher(dipendenza.getTargetClass().getPackageName());
                    if (interno.matches() && !INTERNO_PER_IL_WEB.contains(String.valueOf(interno.group(2)))) {
                        eventi.add(SimpleConditionEvent.satisfied(dipendenza, dipendenza.getDescription()));
                    }
                }
            }
        };
    }

    private static Stream<String> percorsiApi(Path sorgente) {
        try {
            Matcher percorso = PERCORSO_API.matcher(Files.readString(sorgente));
            return percorso.results().map(r -> sorgente.getFileName() + ": " + r.group());
        } catch (IOException e) {
            throw new IllegalStateException("Sorgente non leggibile: " + sorgente, e);
        }
    }

    private static Optional<String> modulo(String nomePackage) {
        Matcher modulo = MODULO.matcher(nomePackage);
        return modulo.matches() ? Optional.of(modulo.group(1)) : Optional.empty();
    }
}
