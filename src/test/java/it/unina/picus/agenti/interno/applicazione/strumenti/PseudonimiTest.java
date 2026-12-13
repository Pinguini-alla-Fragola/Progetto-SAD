package it.unina.picus.agenti.interno.applicazione.strumenti;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Assistenti AI: pseudonimi degli operatori")
class PseudonimiTest {

    private static final String CHIAVE = "chiave-di-prova-lunga-almeno-trentadue-caratteri";

    @Test
    @DisplayName("Lo stesso account con la stessa chiave ha sempre lo stesso pseudonimo, di sei cifre esadecimali")
    void stabile() {
        UUID account = UUID.fromString("7d0f1c4e-8a3b-4f2a-9c1d-2b3e4f5a6b7c");

        String primo = new Pseudonimi(CHIAVE).operatore(account);

        assertThat(primo).matches("Operatore [0-9A-F]{6}").isEqualTo(new Pseudonimi(" " + CHIAVE + " ")
                .operatore(account));
        assertThat(new Pseudonimi("un'altra chiave del server").operatore(account)).isNotEqualTo(primo);
    }

    @Test
    @DisplayName("Senza chiave ogni avvio ne sceglie una nuova")
    void senzaChiave() {
        UUID account = UUID.randomUUID();

        assertThat(new Pseudonimi("").operatore(account)).matches("Operatore [0-9A-F]{6}")
                .isNotEqualTo(new Pseudonimi(null).operatore(account));
    }

    @Test
    @DisplayName("Mille operatori diversi hanno quasi sempre pseudonimi diversi")
    void pocheCollisioni() {
        Pseudonimi pseudonimi = new Pseudonimi(CHIAVE);
        Set<String> visti = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            visti.add(pseudonimi.codice(new UUID(0, i)));
        }

        assertThat(visti).hasSizeGreaterThan(990);
    }
}
