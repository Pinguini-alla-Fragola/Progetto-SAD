package it.unina.picus;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import java.time.ZoneId;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import it.unina.picus.shared.OraDiRoma;

/** L'ora italiana ha una sola definizione: {@link OraDiRoma#FUSO}. */
@Tag("unit")
@DisplayName("Architettura: un solo fuso orario")
class FusoOrarioUnicoTest {

    private static final JavaClasses CLASSI = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_JARS)
            .importPackages("it.unina.picus");

    @Test
    @DisplayName("Solo OraDiRoma costruisce un fuso orario dal nome")
    void soloOraDiRomaCostruisceIlFuso() {
        noClasses().that().doNotBelongToAnyOf(OraDiRoma.class)
                .should().callMethod(ZoneId.class, "of", String.class)
                .because("il fuso di Roma è OraDiRoma.FUSO (DUP-104)")
                .check(CLASSI);
    }
}
