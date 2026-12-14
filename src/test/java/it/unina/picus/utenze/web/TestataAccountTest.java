package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.PreferenzeAccount.Intestazione;
import it.unina.picus.utenze.interno.dominio.AspettoInterfaccia;
import it.unina.picus.utenze.interno.dominio.TemaInterfaccia;
import it.unina.picus.utenze.web.OpzioniInterfaccia.Opzione;
import it.unina.picus.utenze.web.TestataAccount.SezioneAccount;

/**
 * Test di unità della #381 sui dati del menu dell'account preparati per la testata di ogni pagina (story #378,
 * criteri 1, 2, 3, 4 e 6).
 *
 * Classi di equivalenza sul ruolo (Banco, OPT, Operatore), sulla foto (OPT con foto, OPT senza foto, altri ruoli) e
 * sulla scelta dell'interfaccia (ogni coppia di tema e aspetto). Per ogni ruolo si verificano la voce personale
 * prevista dalla story (Impostazioni per il Banco, Profilo per OPT e Operatore) con la sua destinazione, il nome del
 * ruolo e l'area, e che tema, aspetto, elenchi e voci di Aiuto siano quelli dell'unico elenco del sistema.
 */
@Tag("task-381")
@Tag("unit")
@DisplayName("#381 Dati del menu dell'account nella testata")
class TestataAccountTest {

    /** Voci di Aiuto del profilo ordinario, come le prepara l'intercettore fuori dalla demo. */
    private static final List<ContenutoAiuto.VoceAiuto> AIUTO = ContenutoAiuto.voci(false);

    private static final UUID ACCOUNT = UUID.fromString("5c1e7a90-2b3d-4f8e-a6c4-9d0f1e2a3b4c");

    @ParameterizedTest(name = "{0} -> {1} {2}")
    @CsvSource({
        "BANCO,     Impostazioni, /banco/dashboard#impostazioni, settings, Banco,                  banco",
        "OPT,       Profilo,      /opt/dashboard#profilo,        profile,  Organizzazione partner, opt",
        "OPERATORE, Profilo,      /operatore/dashboard#sicurezza, profile, Operatore,              operatore"
    })
    @DisplayName("CA-02/CA-03 Ogni ruolo ha la sua voce personale, il nome del ruolo e la sua area")
    void vocePersonaleDelRuolo(RuoloUtente ruolo, String etichetta, String indirizzo, String icona,
                               String nomeRuolo, String area) {
        TestataAccount testata = TestataAccount.di(intestazione(ruolo, null), AIUTO);

        assertThat(testata.sezione()).isEqualTo(new SezioneAccount(etichetta, indirizzo, icona));
        assertThat(testata.sezione()).isEqualTo(SezioneAccount.di(ruolo));
        assertThat(testata.ruolo()).isEqualTo(nomeRuolo);
        assertThat(testata.area()).isEqualTo(area);
        assertThat(testata.sezione().indirizzo()).startsWith("/" + area + "/dashboard#");
    }

    @Test
    @DisplayName("CA-02 Solo il Banco vede Impostazioni; OPT e Operatore non le raggiungono dal menu")
    void impostazioniSoloAlBanco() {
        assertThat(SezioneAccount.di(RuoloUtente.BANCO).etichetta()).isEqualTo("Impostazioni");
        assertThat(SezioneAccount.di(RuoloUtente.OPT).etichetta()).isNotEqualTo("Impostazioni");
        assertThat(SezioneAccount.di(RuoloUtente.OPERATORE).etichetta()).isNotEqualTo("Impostazioni");
        assertThat(SezioneAccount.di(RuoloUtente.OPT).indirizzo()).doesNotContain("impostazioni");
        assertThat(SezioneAccount.di(RuoloUtente.OPERATORE).indirizzo()).doesNotContain("impostazioni");
    }

    @Test
    @DisplayName("CA-01 Nome e iniziali vengono dal nome dell'account")
    void nomeEIniziali() {
        TestataAccount testata = TestataAccount.di(intestazione(RuoloUtente.OPT, null), AIUTO);

        assertThat(testata.nome()).isEqualTo("Caritas Napoli");
        assertThat(testata.iniziali()).isEqualTo("CN");
    }

    @Test
    @DisplayName("CA-01 Una OPT con foto ha l'indirizzo della sua foto, con la versione per non rivedere la vecchia")
    void optConFoto() {
        TestataAccount testata = TestataAccount.di(intestazione(RuoloUtente.OPT, 1_733_000_000_123L), AIUTO);

        assertThat(testata.urlFoto()).isEqualTo("/api/erogatori/opt/" + ACCOUNT + "/foto?v=1733000000123");
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(RuoloUtente.class)
    @DisplayName("CA-01 Senza foto il cerchio mostra le iniziali: nessun indirizzo di foto")
    void senzaFoto(RuoloUtente ruolo) {
        assertThat(TestataAccount.di(intestazione(ruolo, null), AIUTO).urlFoto()).isNull();
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({
        "PINGUINI_ALLA_FRAGOLA, CHIARO",
        "PINGUINI_ALLA_FRAGOLA, SCURO",
        "PINGUINI_ALLA_FRAGOLA, AUTOMATICO",
        "BANCO_ALIMENTARE,      CHIARO",
        "BANCO_ALIMENTARE,      SCURO",
        "BANCO_ALIMENTARE,      AUTOMATICO"
    })
    @DisplayName("CA-04 La pagina riceve i codici della coppia scelta, gli stessi che l'API accetta")
    void temaEAspettoDellaPagina(TemaInterfaccia tema, AspettoInterfaccia aspetto) {
        TestataAccount testata = TestataAccount.di(new Intestazione(ACCOUNT, "Banco Napoli", RuoloUtente.BANCO, tema,
            aspetto, null), AIUTO);

        assertThat(testata.tema()).isEqualTo(tema.name());
        assertThat(testata.aspetto()).isEqualTo(aspetto.name());
        assertThat(testata.temi()).extracting(Opzione::codice).contains(testata.tema());
        assertThat(testata.aspetti()).extracting(Opzione::codice).contains(testata.aspetto());
    }

    @Test
    @DisplayName("CA-04 Gli elenchi del menu sono tutti e soli i temi e gli aspetti del sistema, nel loro ordine")
    void elenchiCompleti() {
        TestataAccount testata = TestataAccount.di(intestazione(RuoloUtente.BANCO, null), AIUTO);

        assertThat(testata.temi()).extracting(Opzione::codice)
            .containsExactly("PINGUINI_ALLA_FRAGOLA", "BANCO_ALIMENTARE");
        assertThat(testata.temi()).extracting(Opzione::etichetta)
            .containsExactly("Pinguini alla Fragola", "Banco Alimentare della Campania");
        assertThat(testata.aspetti()).extracting(Opzione::codice).containsExactly("CHIARO", "SCURO", "AUTOMATICO");
        assertThat(testata.aspetti()).extracting(Opzione::etichetta).containsExactly("Chiaro", "Scuro", "Automatico");
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(RuoloUtente.class)
    @DisplayName("CA-06 Le voci di Aiuto sono le stesse per ogni ruolo, nell'ordine del menu")
    void aiutoUgualePerOgniRuolo(RuoloUtente ruolo) {
        assertThat(TestataAccount.di(intestazione(ruolo, null), AIUTO).aiuto())
            .extracting(ContenutoAiuto.VoceAiuto::titolo, ContenutoAiuto.VoceAiuto::pubblicata)
            .containsExactly(tuple("Manuale d’uso", true), tuple("Cookie policy", false),
                tuple("Privacy policy", false));
    }

    @Test
    @DisplayName("CA-06 La testata riporta le voci di Aiuto ricevute: nel profilo demo le informative sono pubblicate")
    void aiutoDelProfiloDemo() {
        List<ContenutoAiuto.VoceAiuto> demo = ContenutoAiuto.voci(true);

        assertThat(TestataAccount.di(intestazione(RuoloUtente.OPT, null), demo).aiuto())
            .containsExactlyElementsOf(demo)
            .extracting(ContenutoAiuto.VoceAiuto::pubblicata)
            .containsOnly(true);
    }

    private static Intestazione intestazione(RuoloUtente ruolo, Long fotoVersione) {
        return new Intestazione(ACCOUNT, "Caritas Napoli", ruolo, TemaInterfaccia.PREDEFINITO,
            AspettoInterfaccia.PREDEFINITO, fotoVersione);
    }
}
