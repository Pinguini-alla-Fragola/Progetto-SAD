package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.ErogatoreCandidato;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;

/**
 * Transizioni della pratica usate dal coordinamento (#49): presa in carico esplicita e
 * assegnazione che registra insieme erogatore, ambito e In programmazione.
 */
@DisplayName("Transizioni di presa in carico e assegnazione della richiesta")
@Tag("unit")
class RichiestaDiMisuraTest {

    @Test
    @DisplayName("La presa in carico porta una richiesta Creata in Presa in carico senza cambiare altri dati")
    void presaInCaricoDaCreata() {
        var creata = richiesta(StatoRichiesta.CREATA);

        var presa = creata.prendiInCarico();

        assertThat(presa.stato()).isEqualTo(StatoRichiesta.PRESA_IN_CARICO);
        assertThat(presa).usingRecursiveComparison().ignoringFields("stato").isEqualTo(creata);
        assertThat(creata.stato()).as("la pratica originale è immutabile").isEqualTo(StatoRichiesta.CREATA);
    }

    @ParameterizedTest(name = "da {0}")
    @EnumSource(value = StatoRichiesta.class, names = "CREATA", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("La presa in carico è in conflitto con ogni stato diverso da Creata")
    void presaInCaricoRifiutataNegliAltriStati(StatoRichiesta stato) {
        var richiesta = richiesta(stato);

        assertThatThrownBy(richiesta::prendiInCarico).isInstanceOf(ConflittoRichiestaException.class);
    }

    @Test
    @DisplayName("Ricerca e contatti sono ammessi in Presa in carico")
    void verificaPresaInCaricoSuperata() {
        assertThatNoException().isThrownBy(() -> richiesta(StatoRichiesta.PRESA_IN_CARICO).verificaPresaInCarico());
    }

    @ParameterizedTest(name = "in {0}")
    @EnumSource(value = StatoRichiesta.class, names = "PRESA_IN_CARICO", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("Ricerca e contatti sono in conflitto fuori da Presa in carico")
    void verificaPresaInCaricoFallita(StatoRichiesta stato) {
        var richiesta = richiesta(stato);

        assertThatThrownBy(richiesta::verificaPresaInCarico).isInstanceOf(ConflittoRichiestaException.class);
    }

    @Test
    @DisplayName("L'assegnazione registra insieme erogatore, ambito e In programmazione")
    void assegnazioneAtomica() {
        var presa = richiesta(StatoRichiesta.PRESA_IN_CARICO);
        UUID erogatore = UUID.randomUUID();

        var contatto = contatto(presa, erogatore, AmbitoContatto.COMUNE_LIMITROFO, EsitoContatto.DISPONIBILE);

        var assegnata = presa.assegna(contatto, ricerca(contatto));

        assertThat(assegnata.stato()).isEqualTo(StatoRichiesta.IN_PROGRAMMAZIONE);
        assertThat(assegnata.erogatoreId()).isEqualTo(erogatore);
        assertThat(assegnata.erogatoreAmbito()).isEqualTo(AmbitoContatto.COMUNE_LIMITROFO);
        assertThat(assegnata.accordo()).isNull();
        assertThat(assegnata).usingRecursiveComparison()
                .ignoringFields("stato", "erogatoreId", "erogatoreAmbito").isEqualTo(presa);
        assertThat(presa.erogatoreId()).as("la pratica originale resta senza assegnatario").isNull();
    }

    @ParameterizedTest(name = "da {0}")
    @EnumSource(value = StatoRichiesta.class, names = "PRESA_IN_CARICO", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("L'assegnazione è in conflitto fuori da Presa in carico")
    void assegnazioneRifiutataNegliAltriStati(StatoRichiesta stato) {
        var richiesta = richiesta(stato);

        var contatto = contatto(richiesta, UUID.randomUUID(), AmbitoContatto.STESSO_COMUNE, EsitoContatto.DISPONIBILE);

        assertThatThrownBy(() -> richiesta.assegna(contatto, ricerca(contatto)))
                .isInstanceOf(ConflittoRichiestaException.class);
    }

    @Test
    @DisplayName("L'assegnazione richiede il contatto")
    void assegnazioneSenzaContatto() {
        var presa = richiesta(StatoRichiesta.PRESA_IN_CARICO);

        assertThatThrownBy(() -> presa.assegna(null, RicercaPratica.di(List.of(), List::of)))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("Si assegna solo un contatto che attesta disponibilità")
    void assegnazioneSenzaDisponibilita() {
        var presa = richiesta(StatoRichiesta.PRESA_IN_CARICO);
        var contatto = contatto(presa, UUID.randomUUID(), AmbitoContatto.STESSO_COMUNE, EsitoContatto.NON_DISPONIBILE);

        assertThatThrownBy(() -> presa.assegna(contatto, ricerca(contatto)))
                .isInstanceOf(ConflittoRichiestaException.class)
                .hasMessage("Il contatto non attesta disponibilità");
    }

    @Test
    @DisplayName("Una risposta superata da un contatto successivo non si assegna")
    void assegnazioneDiRispostaSuperata() {
        var presa = richiesta(StatoRichiesta.PRESA_IN_CARICO);
        UUID erogatore = UUID.randomUUID();
        var prima = contatto(presa, erogatore, AmbitoContatto.STESSO_COMUNE, EsitoContatto.DISPONIBILE);
        var dopo = contatto(presa, erogatore, AmbitoContatto.STESSO_COMUNE, EsitoContatto.NON_DISPONIBILE);

        assertThatThrownBy(() -> presa.assegna(prima, ricerca(prima, dopo)))
                .isInstanceOf(ConflittoRichiestaException.class)
                .hasMessage("La risposta è stata superata da un contatto successivo");
    }

    @Test
    @DisplayName("Con un altro contatto in attesa l'assegnazione aspetta")
    void assegnazioneConContattoInAttesa() {
        var presa = richiesta(StatoRichiesta.PRESA_IN_CARICO);
        var disponibile = contatto(presa, UUID.randomUUID(), AmbitoContatto.STESSO_COMUNE, EsitoContatto.DISPONIBILE);
        var inAttesa = contatto(presa, UUID.randomUUID(), AmbitoContatto.STESSO_COMUNE, EsitoContatto.IN_ATTESA);

        assertThatThrownBy(() -> presa.assegna(disponibile, ricerca(disponibile, inAttesa)))
                .isInstanceOf(ConflittoRichiestaException.class)
                .hasMessage(BloccoRicerca.CONTATTO_IN_ATTESA.messaggio());
    }

    @Test
    @DisplayName("La OPT titolare non eroga la propria richiesta")
    void assegnazioneAllaTitolare() {
        var presa = richiesta(StatoRichiesta.PRESA_IN_CARICO);
        var contatto = contatto(presa, presa.titolareId(), AmbitoContatto.STESSO_COMUNE, EsitoContatto.DISPONIBILE);

        assertThatThrownBy(() -> presa.assegna(contatto, ricerca(contatto)))
                .isInstanceOf(ConflittoRichiestaException.class)
                .hasMessage("La OPT titolare non può erogare la propria richiesta");
    }

    @Test
    @DisplayName("Durante la ricerca il rifiuto aspetta le opzioni da valutare")
    void rifiutoConOpzioniDaValutare() {
        var presa = richiesta(StatoRichiesta.PRESA_IN_CARICO);
        var opzione = new ErogatoreCandidato(UUID.randomUUID(), "Erogatore", null, "napoli",
                AmbitoContatto.STESSO_COMUNE, List.of());

        assertThatThrownBy(() -> presa.rifiuta(RicercaPratica.di(List.of(), () -> List.of(opzione))))
                .isInstanceOf(ConflittoRichiestaException.class)
                .hasMessage(BloccoRicerca.OPZIONI_DA_VALUTARE.messaggio());
        assertThat(presa.rifiuta(RicercaPratica.di(List.of(), List::of)).stato()).isEqualTo(StatoRichiesta.RIFIUTATA);
    }

    @Test
    @DisplayName("In programmazione il rifiuto non guarda la ricerca")
    void rifiutoInProgrammazione() {
        var inProgrammazione = richiesta(StatoRichiesta.IN_PROGRAMMAZIONE);
        var inAttesa = contatto(inProgrammazione, UUID.randomUUID(), AmbitoContatto.STESSO_COMUNE,
                EsitoContatto.IN_ATTESA);

        assertThat(inProgrammazione.rifiuta(ricerca(inAttesa)).stato()).isEqualTo(StatoRichiesta.RIFIUTATA);
    }

    private static ContattoDisponibilita contatto(RichiestaDiMisura pratica, UUID erogatore, AmbitoContatto ambito,
            EsitoContatto esito) {
        return new ContattoDisponibilita(UUID.randomUUID(), pratica.id(), erogatore, ambito, esito,
                Instant.parse("2026-11-01T10:00:00Z"));
    }

    private static RicercaPratica ricerca(ContattoDisponibilita... storico) {
        return RicercaPratica.di(List.of(storico), List::of);
    }

    private static RichiestaDiMisura richiesta(StatoRichiesta stato) {
        return new RichiestaDiMisura(UUID.randomUUID(), UUID.randomUUID(), 1L, TipoDestinatario.PERSONA, "napoli",
                "Descrizione sintetica", Instant.parse("2026-11-01T09:00:00Z"), stato, null, null, null, null);
    }
}
