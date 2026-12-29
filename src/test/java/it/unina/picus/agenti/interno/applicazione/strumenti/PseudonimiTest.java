package it.unina.picus.agenti.interno.applicazione.strumenti;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@DisplayName("Assistenti AI: pseudonimi degli operatori")
@Tag("unit")
@Tag("task-607")
class PseudonimiTest {

    private static final String CHIAVE = "chiave-di-prova-lunga-almeno-trentadue-caratteri";
    private static final UUID LETTORE = UUID.fromString("0f8e2d3c-4b5a-4678-9a0b-1c2d3e4f5a6b");

    @Test
    @DisplayName("Lo stesso account con la stessa chiave ha sempre lo stesso pseudonimo, di sei cifre esadecimali")
    void stabile() {
        UUID account = UUID.fromString("7d0f1c4e-8a3b-4f2a-9c1d-2b3e4f5a6b7c");

        String primo = new Pseudonimi(CHIAVE).operatore(account, LETTORE);

        assertThat(primo).matches("Operatore [0-9A-F]{6}").isEqualTo(new Pseudonimi(" " + CHIAVE + " ")
                .operatore(account, LETTORE));
        assertThat(new Pseudonimi("un'altra chiave del server di almeno 32 byte").operatore(account, LETTORE))
                .isNotEqualTo(primo);
    }

    @Test
    @DisplayName("Senza chiave ogni avvio ne sceglie una nuova")
    void senzaChiave() {
        UUID account = UUID.randomUUID();

        assertThat(new Pseudonimi("").operatore(account, LETTORE)).matches("Operatore [0-9A-F]{6}")
                .isNotEqualTo(new Pseudonimi(null).operatore(account, LETTORE));
    }

    @Test
    @DisplayName("Mille operatori diversi hanno quasi sempre pseudonimi diversi")
    void pocheCollisioni() {
        Pseudonimi pseudonimi = new Pseudonimi(CHIAVE);
        Set<String> visti = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            visti.add(pseudonimi.codice(new UUID(0, i), LETTORE));
        }

        assertThat(visti).hasSizeGreaterThan(990);
    }

    @Test
    void sogliaInByteUtf8() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new Pseudonimi("x".repeat(31)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new Pseudonimi("x".repeat(32)).codice(UUID.randomUUID(), LETTORE)).hasSize(Pseudonimi.CIFRE);
        assertThat(new Pseudonimi("è".repeat(16)).codice(UUID.randomUUID(), LETTORE)).hasSize(Pseudonimi.CIFRE);
    }

    @Test
    @DisplayName("Lo pseudonimo dipende da chi legge: stabile per lo stesso account, diverso per un altro")
    void perLettore() {
        Pseudonimi pseudonimi = new Pseudonimi(CHIAVE);
        UUID operatore = UUID.randomUUID();
        UUID primo = UUID.randomUUID();
        UUID secondo = UUID.randomUUID();

        assertThat(pseudonimi.operatore(operatore, primo)).matches("Operatore [0-9A-F]{6}")
                .isEqualTo(pseudonimi.operatore(operatore, primo))
                .isNotEqualTo(pseudonimi.operatore(operatore, secondo));
    }
}
