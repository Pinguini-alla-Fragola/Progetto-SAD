package it.unina.picus.comunicazioni.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoDestinatari;
import it.unina.picus.shared.Errori;

/** La regola sugli allegati delega il controllo della struttura dei file binari, senza librerie nel dominio. */
@Tag("unit")
@DisplayName("Regola sugli allegati")
class RegolaAllegatiTest {

    private static final byte[] PDF = "%PDF-1.7 contenuto sintetico".getBytes(StandardCharsets.ISO_8859_1);
    private static final byte[] TESTO = "Testo sintetico\n".getBytes(StandardCharsets.UTF_8);

    private final List<TipoAllegato> verificati = new ArrayList<>();

    @Test
    @DisplayName("Un file binario che la verifica non riesce ad aprire è rifiutato")
    void binarioDanneggiato() {
        var errori = verifica(new RegolaAllegati(this::nonApribile), new AllegatoRicevuto("documento.pdf", PDF));

        assertThat(errori.perCampo()).containsEntry(CampoComunicazione.ALLEGATI,
                "Un allegato è danneggiato o incompleto e non si può aprire");
        assertThat(verificati).containsExactly(TipoAllegato.PDF);
    }

    @Test
    @DisplayName("Un file binario integro è accettato")
    void binarioIntegro() {
        var errori = verifica(new RegolaAllegati((tipo, contenuto) -> true),
                new AllegatoRicevuto("documento.pdf", PDF));

        assertThat(errori.perCampo()).isEmpty();
    }

    @Test
    @DisplayName("Il testo è già controllato mentre lo si riconosce e non passa dalla verifica della struttura")
    void testoSenzaVerifica() {
        var errori = verifica(new RegolaAllegati(this::nonApribile), new AllegatoRicevuto("nota.txt", TESTO));

        assertThat(errori.perCampo()).isEmpty();
        assertThat(verificati).as("tipi passati alla verifica della struttura").isEmpty();
    }

    private boolean nonApribile(TipoAllegato tipo, byte[] contenuto) {
        verificati.add(tipo);
        return false;
    }

    private static Errori verifica(RegolaAllegati regola, AllegatoRicevuto allegato) {
        var bozza = new BozzaComunicazione("Titolo", "Testo", TipoDestinatari.TUTTE_LE_OPT, Set.of(),
                LetturaGruppo.LEGGIBILE, List.of(allegato), GenereComunicazione.COMUNICAZIONE);
        var errori = new Errori();
        regola.verifica(bozza, errori);
        return errori;
    }
}
