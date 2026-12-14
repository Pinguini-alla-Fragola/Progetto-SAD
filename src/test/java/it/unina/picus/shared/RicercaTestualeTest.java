package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.text.Normalizer;
import java.util.Locale;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Ricerca libera degli elenchi: parole, accenti e caratteri speciali di like. */
@Tag("unit")
@DisplayName("Ricerca libera negli elenchi")
class RicercaTestualeTest {

    @Test
    @DisplayName("Il testo si divide in parole senza accenti né maiuscole, senza ripetizioni e senza parole "
            + "già comprese")
    void parole() {
        assertThat(RicercaTestuale.termini("  Giulia   RÓSSI napoli rossi "))
                .containsExactly("giulia", "rossi", "napoli");
        assertThat(RicercaTestuale.termini("Napoli nap")).containsExactly("napoli");
        assertThat(RicercaTestuale.termini("ÀÉÎÕÜ çñ ÿ")).containsExactly("aeiou", "cn", "y");
        assertThat(RicercaTestuale.termini(Normalizer.normalize("Carità", Normalizer.Form.NFD)))
                .containsExactly("carita");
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
    @DisplayName("Lettere accentate uniche e lettere seguite dall'accento combinante danno la stessa parola")
    void accentiScomposti() {
        String composto = Normalizer.normalize("Róssi Carità", Normalizer.Form.NFC);
        String scomposto = Normalizer.normalize("Róssi Carità", Normalizer.Form.NFD);

        assertThat(scomposto).isNotEqualTo(composto);
        assertThat(RicercaTestuale.termini(scomposto)).containsExactly("rossi", "carita");
        assertThat(RicercaTestuale.modello(scomposto)).isEqualTo(RicercaTestuale.modello(composto));
        assertThat(RicercaTestuale.contieneParola(scomposto, "rossi")).isTrue();
        assertThat(RicercaTestuale.contieneParola("Rossi", scomposto.substring(0, 5))).isTrue();
        assertThat(RicercaTestuale.termini("Ελλάδα Ṭhāṇe")).containsExactly("ελλαδα", "thane");
    }

    @Test
    @DisplayName("La sigma finale greca vale come sigma ordinaria, come dopo il minuscolo di PostgreSQL")
    void sigmaFinale() {
        assertThat("ΝΙΚΟΣ".toLowerCase(Locale.ROOT)).isEqualTo("νικος");
        assertThat(RicercaTestuale.termini("ΝΙΚΟΣ Νίκος νικοσ")).containsExactly("νικοσ");
        assertThat(RicercaTestuale.modello("ΝΙΚΟΣ")).isEqualTo("%νικοσ%");
        assertThat(RicercaTestuale.modello("ν_κος%")).isEqualTo("%ν!_κοσ!%%");
        assertThat(RicercaTestuale.contieneParola("Νίκος Παπαδόπουλος", "ΝΙΚΟΣ")).isTrue();
        assertThat(RicercaTestuale.contieneParola("ΝΙΚΟΣ", "νικος")).isTrue();
    }

    @Test
    @DisplayName("Toglie gli stessi segni del filtro delle pagine, comprese le vocali brevi arabe e i punti ebraici")
    void segniNonLatini() {
        assertThat(RicercaTestuale.termini("مُحَمَّد علي")).containsExactly("محمد", "علي");
        assertThat(RicercaTestuale.modello("مُحَمَّد_%")).isEqualTo("%محمد!_!%%");
        assertThat(RicercaTestuale.contieneParola("محمد حسن", "مُحَمَّد")).isTrue();
        assertThat(RicercaTestuale.contieneParola("مُحَمَّد علي", "محمد")).isTrue();
        assertThat(RicercaTestuale.termini("שָׁלוֹם")).containsExactly("שלום");
        assertThat(RicercaTestuale.termini("ガ")).containsExactly("カ");
    }

    @Test
    @DisplayName("La condizione applica la stessa funzione al campo e al modello")
    void condizione() {
        assertThat(RicercaTestuale.contiene("a.nome", "modello0"))
                .isEqualTo("senza_accenti(a.nome) like senza_accenti(:modello0) escape '!'");
        assertThat("x\u0301\u064e\u05b4\ufe20\ud83a\udd44".replaceAll(RicercaTestuale.SEGNI_DIACRITICI, ""))
                .isEqualTo("x");
    }

    @Test
    @DisplayName("Le etichette calcolate fuori dal database si confrontano con la stessa regola")
    void etichette() {
        assertThat(RicercaTestuale.contieneParola("In attesa di attivazione", "ATTIV")).isTrue();
        assertThat(RicercaTestuale.contieneParola("Revocato", "revocàto")).isTrue();
        assertThat(RicercaTestuale.contieneParola("Operatore", "opt")).isFalse();
    }
}
