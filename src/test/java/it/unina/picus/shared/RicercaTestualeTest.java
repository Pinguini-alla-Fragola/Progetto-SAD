package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.text.Normalizer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Ricerca libera degli elenchi: parole, accenti e caratteri speciali di like. */
@DisplayName("Ricerca libera negli elenchi")
class RicercaTestualeTest {

    @Test
    @DisplayName("Il testo si divide in parole senza accenti né maiuscole, senza ripetizioni e senza parole già comprese")
    void parole() {
        assertThat(RicercaTestuale.termini("  Giulia   RÓSSI napoli rossi ")).containsExactly("giulia", "rossi", "napoli");
        assertThat(RicercaTestuale.termini("Napoli nap")).containsExactly("napoli");
        assertThat(RicercaTestuale.termini("ÀÉÎÕÜ çñ ÿ")).containsExactly("aeiou", "cn", "y");
        assertThat(RicercaTestuale.termini(Normalizer.normalize("Carità", Normalizer.Form.NFD))).containsExactly("carita");
        assertThat(RicercaTestuale.termini("   ")).isEmpty();
        assertThat(RicercaTestuale.termini(null)).isEmpty();
        assertThat(RicercaTestuale.parole("Napoli nap NAPOLI")).containsExactly("napoli", "nap");
    }

    @Test
    @DisplayName("Il modello trova la parola ovunque, senza accenti, e lascia letterali i caratteri speciali di like")
    void modello() {
        assertThat(RicercaTestuale.modello("Carità")).isEqualTo("%carita%");
        assertThat(RicercaTestuale.modello("50%_a!b")).isEqualTo("%50!%!_a!!b%");
    }

    @Test
    @DisplayName("La condizione toglie gli accenti dal campo con la stessa tabella usata per la parola")
    void condizione() {
        String condizione = RicercaTestuale.contiene("a.nome", "modello0");

        assertThat(condizione).startsWith("cast(function('translate', lower(a.nome), '")
                .endsWith("') as String) like :modello0 escape '!'");
        String[] tabelle = condizione.split("'");
        String con = tabelle[3];
        String senza = tabelle[5];
        assertThat(con).hasSameSizeAs(senza).contains("à", "Ó", "ç", "Ž");
        for (int i = 0; i < con.length(); i++) {
            String lettera = String.valueOf(con.charAt(i));
            assertThat(RicercaTestuale.modello(lettera)).isEqualTo("%" + senza.charAt(i) + "%");
            assertThat(Normalizer.normalize(lettera, Normalizer.Form.NFD).toLowerCase().charAt(0)).isEqualTo(senza.charAt(i));
        }
    }

    @Test
    @DisplayName("Le etichette calcolate fuori dal database si confrontano con la stessa regola")
    void etichette() {
        assertThat(RicercaTestuale.contieneParola("In attesa di attivazione", "ATTIV")).isTrue();
        assertThat(RicercaTestuale.contieneParola("Revocato", "revocàto")).isTrue();
        assertThat(RicercaTestuale.contieneParola("Operatore", "opt")).isFalse();
    }
}
