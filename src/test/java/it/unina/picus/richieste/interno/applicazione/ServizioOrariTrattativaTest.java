package it.unina.picus.richieste.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import it.unina.picus.catalogo.api.CatalogoApi.FasciaSettimanale;
import it.unina.picus.catalogo.api.GestioneOffertaOptApi;
import it.unina.picus.richieste.api.OrariTrattativaApi.FasciaOraria;
import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.shared.AccessoNegatoException;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.api.UtenzeApi.AccountSintetico;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;

/**
 * Test di unità di ServizioOrariTrattativa con le porte simulate (#659, criteri 3 e 4).
 *
 * Il servizio legge gli orari indicativi per il selettore dell'appuntamento ricavando OPT e misura dalla
 * pratica salvata, mai dal client. Il contratto (OrariTrattativaApi) distingue tre risposte: orari della misura
 * assegnata; elenco vuoto per un'offerta storica da completare; nessuna risposta quando basta il selettore
 * ordinario, cioè con trattativa chiusa, erogatore operatore o offerta ritirata. Chi non partecipa alla
 * trattativa riceve un diniego prima di qualsiasi lettura di utenze o catalogo.
 *
 * Il catalogo è interrogato solo per la misura della pratica (orariOffertaOpt): vuoto se la misura non è più
 * offerta, elenco vuoto per l'offerta storica. Il servizio converte le fasce nel tipo FasciaOraria dell'API.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("#659 · Orari della trattativa letti dalla pratica")
@Tag("unit")
@Tag("task-659")
class ServizioOrariTrattativaTest {

    private static final long MISURA = 1L;
    private static final long ALTRA_MISURA = 2L;
    private static final FasciaSettimanale LUNEDI = new FasciaSettimanale(1, "09:00", "11:00");
    private static final FasciaSettimanale POMERIGGIO = new FasciaSettimanale(1, "14:00", "16:00");

    @Mock
    private RichiestaRepository richieste;
    @Mock
    private UtenzeApi utenze;
    @Mock
    private GestioneOffertaOptApi offerte;

    private ServizioOrariTrattativa servizio;

    private final UUID titolare = UUID.randomUUID();
    private final UUID assegnataria = UUID.randomUUID();
    private final IdentitaAutenticata banco = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);
    private final IdentitaAutenticata erogatrice = new IdentitaAutenticata(assegnataria, RuoloUtente.OPT);

    @BeforeEach
    void prepara() {
        servizio = new ServizioOrariTrattativa(richieste, utenze, offerte);
    }

    @Test
    @DisplayName("Banco e assegnataria ricevono solo le fasce della misura della pratica, non quelle di altre misure")
    void soloLaMisuraDellaPratica() {
        UUID id = pratica(StatoRichiesta.IN_PROGRAMMAZIONE, assegnataria);
        account(assegnataria, RuoloUtente.OPT);
        when(offerte.orariOffertaOpt(any(), eq(assegnataria), eq(MISURA)))
            .thenReturn(Optional.of(List.of(LUNEDI, POMERIGGIO)));

        for (IdentitaAutenticata parte : List.of(banco, erogatrice)) {
            assertThat(servizio.orari(parte, id)).contains(List.of(
                new FasciaOraria(1, "09:00", "11:00"), new FasciaOraria(1, "14:00", "16:00")));
            verify(offerte).orariOffertaOpt(parte, assegnataria, MISURA);
        }
        verify(offerte, never()).orariOffertaOpt(any(), any(), eq(ALTRA_MISURA));
        verify(offerte, never()).elencoOffertaOpt(any(), any());
    }

    @Test
    @DisplayName("Un'offerta storica senza orari dà un elenco vuoto, non l'assenza di risposta")
    void offertaStoricaDaCompletare() {
        UUID id = pratica(StatoRichiesta.IN_PROGRAMMAZIONE, assegnataria);
        account(assegnataria, RuoloUtente.OPT);
        when(offerte.orariOffertaOpt(banco, assegnataria, MISURA)).thenReturn(Optional.of(List.of()));

        assertThat(servizio.orari(banco, id)).hasValue(List.of());
    }

    @Test
    @DisplayName("Con l'offerta della misura ritirata non c'è risposta: resta il selettore ordinario")
    void offertaRitirata() {
        UUID id = pratica(StatoRichiesta.IN_PROGRAMMAZIONE, assegnataria);
        account(assegnataria, RuoloUtente.OPT);
        when(offerte.orariOffertaOpt(banco, assegnataria, MISURA)).thenReturn(Optional.empty());

        assertThat(servizio.orari(banco, id)).isEmpty();
    }

    @Test
    @DisplayName("Con un operatore assegnato non si leggono offerte: il selettore resta quello ordinario")
    void erogatoreOperatore() {
        UUID operatore = UUID.randomUUID();
        UUID id = pratica(StatoRichiesta.IN_PROGRAMMAZIONE, operatore);
        account(operatore, RuoloUtente.OPERATORE);

        assertThat(servizio.orari(banco, id)).isEmpty();
        assertThat(servizio.orari(new IdentitaAutenticata(operatore, RuoloUtente.OPERATORE), id)).isEmpty();
        verifyNoInteractions(offerte);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = StatoRichiesta.class, names = {"CONFERMATA", "RIFIUTATA", "ANNULLATA"})
    @DisplayName("A trattativa chiusa non c'è risposta, e non si consultano né utenze né offerte")
    void trattativaChiusa(StatoRichiesta stato) {
        UUID id = pratica(stato, assegnataria);

        assertThat(servizio.orari(banco, id)).isEmpty();
        verifyNoInteractions(utenze, offerte);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = StatoRichiesta.class, names = {"CREATA", "PRESA_IN_CARICO"})
    @DisplayName("Prima dell'assegnazione non c'è trattativa e quindi nessun orario da mostrare")
    void primaDellAssegnazione(StatoRichiesta stato) {
        UUID id = pratica(stato, null);

        assertThat(servizio.orari(banco, id)).isEmpty();
        verifyNoInteractions(utenze, offerte);
    }

    @Test
    @DisplayName("La OPT titolare, un'altra OPT e un operatore estraneo sono respinti prima di leggere l'offerta")
    void estraneiRespinti() {
        UUID id = pratica(StatoRichiesta.IN_PROGRAMMAZIONE, assegnataria);

        for (IdentitaAutenticata estraneo : List.of(
            new IdentitaAutenticata(titolare, RuoloUtente.OPT),
            new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPT),
            new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPERATORE))) {
            assertThatThrownBy(() -> servizio.orari(estraneo, id)).isInstanceOf(AccessoNegatoException.class);
        }
        verifyNoInteractions(utenze, offerte);
    }

    @Test
    @DisplayName("Senza identità o con un ruolo assente la lettura è negata prima di cercare la pratica")
    void senzaIdentita() {
        UUID id = UUID.randomUUID();

        assertThatThrownBy(() -> servizio.orari(null, id)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> servizio.orari(new IdentitaAutenticata(UUID.randomUUID(), null), id))
            .isInstanceOf(SecurityException.class);
        verifyNoInteractions(richieste, utenze, offerte);
    }

    @Test
    @DisplayName("Una pratica inesistente o un erogatore non più presente danno risorsa non trovata")
    void risorseMancanti() {
        UUID inesistente = UUID.randomUUID();
        when(richieste.cercaPerId(inesistente)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> servizio.orari(banco, inesistente))
            .isInstanceOf(RisorsaRichiesteNonTrovataException.class);

        UUID id = pratica(StatoRichiesta.IN_PROGRAMMAZIONE, assegnataria);
        when(utenze.cercaAccount(assegnataria)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> servizio.orari(banco, id)).isInstanceOf(RisorsaRichiesteNonTrovataException.class);
        verifyNoInteractions(offerte);
    }

    @Test
    @DisplayName("Dopo un cambio di assegnazione l'erogatrice precedente non vede più gli orari")
    void cambioDiAssegnazione() {
        UUID nuova = UUID.randomUUID();
        UUID id = pratica(StatoRichiesta.IN_PROGRAMMAZIONE, nuova);

        assertThatThrownBy(() -> servizio.orari(erogatrice, id)).isInstanceOf(AccessoNegatoException.class);
        verifyNoInteractions(offerte);
    }

    private UUID pratica(StatoRichiesta stato, UUID erogatore) {
        UUID id = UUID.randomUUID();
        var richiesta = new RichiestaDiMisura(id, titolare, MISURA, TipoDestinatario.PERSONA, "napoli",
            "Descrizione sintetica", Instant.parse("2026-12-20T09:00:00Z"), stato, erogatore, null, null,
            erogatore == null ? null : AmbitoContatto.STESSO_COMUNE);
        when(richieste.cercaPerId(id)).thenReturn(Optional.of(richiesta));
        return id;
    }

    private void account(UUID id, RuoloUtente ruolo) {
        when(utenze.cercaAccount(id)).thenReturn(Optional.of(
            new AccountSintetico(id, "Erogatore sintetico", ruolo, StatoUtenza.ATTIVO)));
    }
}
