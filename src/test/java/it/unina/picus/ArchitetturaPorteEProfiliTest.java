package it.unina.picus;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

/**
 * Regole venute dal piano di qualità del 10 dicembre: un adattatore di persistenza non scrive attraverso le porte di
 * altri adattatori (ARCH-101), le interfacce {@code ...Api} delle comunicazioni servono ad altri moduli (ARCH-106), e
 * {@code @Profile} nomina solo profili che esistono (DEAD-103). In richieste, catalogo e utenze anche il proprio
 * {@code web} passa dalle {@code api}: la regola sulle api vale per ora solo per le comunicazioni.
 */
@Tag("unit")
@DisplayName("Architettura: porte di persistenza, api usate da fuori e profili dichiarati")
class ArchitetturaPorteEProfiliTest {

    private static final String RADICE = "it.unina.picus";
    private static final Pattern MODULO = Pattern.compile("^it\\.unina\\.picus\\.([a-z]+)(\\..*)?$");
    /** Profili che la configurazione o i comandi di avvio attivano. */
    private static final Set<String> PROFILI_DICHIARATI = Set.of("demo", "dev", "test", "mailpit");
    private static final Pattern NOME_PROFILO = Pattern.compile("[A-Za-z][\\w-]*");

    private static final JavaClasses CLASSI = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_JARS)
            .importPackages(RADICE);

    @Test
    @DisplayName("Un adattatore di persistenza usa solo le porte che implementa, non quelle degli altri adattatori")
    void adattatoriDiPersistenzaIndipendenti() {
        classes().that().resideInAPackage("..interno.persistenza..")
                .should(usareSoloLePorteCheImplementa())
                .check(CLASSI);
    }

    @Test
    @DisplayName("Ogni interfaccia ...Api delle comunicazioni è usata da almeno un altro modulo")
    void apiDelleComunicazioniUsateDaAltriModuli() {
        classes().that().resideInAPackage(RADICE + ".comunicazioni.api..").and().areInterfaces().and().haveSimpleNameEndingWith("Api")
                .should(essereUsateDaUnAltroModulo())
                .check(CLASSI);
    }

    @Test
    @DisplayName("@Profile nomina solo profili dichiarati")
    void profiliDichiarati() {
        List<String> sconosciuti = CLASSI.stream()
                .flatMap(classe -> classe.tryGetAnnotationOfType(Profile.class).stream()
                        .map(profilo -> classe.getName() + " " + Arrays.toString(profilo.value()))
                        .filter(testo -> profiliIn(testo).anyMatch(nome -> !PROFILI_DICHIARATI.contains(nome))))
                .toList();

        assertThat(sconosciuti).isEmpty();
    }

    private static java.util.stream.Stream<String> profiliIn(String testo) {
        String espressioni = testo.substring(testo.indexOf('['));
        Matcher nomi = NOME_PROFILO.matcher(espressioni);
        return nomi.results().map(java.util.regex.MatchResult::group);
    }

    /** Una porta di persistenza è un'interfaccia fuori dalla persistenza che un adattatore di persistenza implementa. */
    private static boolean portaDiPersistenza(JavaClass tipo) {
        return tipo.isInterface() && !tipo.getPackageName().contains(".interno.persistenza")
                && tipo.getAllSubclasses().stream()
                        .anyMatch(sottoclasse -> sottoclasse.getPackageName().contains(".interno.persistenza"));
    }

    private static ArchCondition<JavaClass> usareSoloLePorteCheImplementa() {
        return new ArchCondition<>("usare solo le porte di persistenza che implementa") {
            @Override
            public void check(JavaClass classe, ConditionEvents eventi) {
                for (Dependency dipendenza : classe.getDirectDependenciesFromSelf()) {
                    JavaClass porta = dipendenza.getTargetClass();
                    if (portaDiPersistenza(porta) && !classe.isAssignableTo(porta.getName())) {
                        eventi.add(SimpleConditionEvent.violated(dipendenza, dipendenza.getDescription()));
                    }
                }
            }
        };
    }

    private static ArchCondition<JavaClass> essereUsateDaUnAltroModulo() {
        return new ArchCondition<>("essere usate da un altro modulo") {
            @Override
            public void check(JavaClass api, ConditionEvents eventi) {
                String modulo = modulo(api);
                boolean usata = api.getDirectDependenciesToSelf().stream()
                        .anyMatch(dipendenza -> !modulo.equals(modulo(dipendenza.getOriginClass())));
                if (!usata) {
                    eventi.add(SimpleConditionEvent.violated(api, api.getName() + " non è usata fuori da " + modulo));
                }
            }
        };
    }

    private static String modulo(JavaClass classe) {
        Matcher trovato = MODULO.matcher(classe.getPackageName());
        return trovato.matches() ? trovato.group(1) : "";
    }
}
