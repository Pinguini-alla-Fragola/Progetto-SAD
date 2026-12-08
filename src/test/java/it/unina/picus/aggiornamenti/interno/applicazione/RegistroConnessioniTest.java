package it.unina.picus.aggiornamenti.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.shared.ControlloSessione;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

import jakarta.servlet.http.HttpSession;

/**
 * Registro delle connessioni (#440): instradamento per ruolo e per account, fusione dei segnali in attesa, limiti per
 * sessione, per account e totale, rimozione dopo un errore di scrittura, di rete o no, battito e chiusure.
 */
@Tag("unit")
@DisplayName("Registro delle connessioni SSE: instradamento, fusione, limiti e chiusure")
class RegistroConnessioniTest {

    private static final Duration SILENZIO = Duration.ofMillis(300);

    private final ControlloSessione controllo = mock(ControlloSessione.class);
    private RegistroConnessioni registro;

    private final IdentitaAutenticata banco = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);
    private final IdentitaAutenticata altroBanco = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);
    private final IdentitaAutenticata opt = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPT);
    private final IdentitaAutenticata operatore = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPERATORE);

    @BeforeEach
    void avvia() {
        registro = registroConLimiti(5, 10, 1000);
    }

    @AfterEach
    void ferma() {
        registro.stop();
        registro.spegniInvii();
    }

    @Test
    @DisplayName("All'apertura il primo evento è pronto, così il browser rilegge una volta")
    void primoEventoPronto() throws Exception {
        CanaleDiProva canale = apri(banco);

        assertThat(canale.prossimo()).isEqualTo(Messaggio.PRONTO);
    }

    @Test
    @DisplayName("Un segnale al ruolo raggiunge ogni connessione del ruolo e nessun'altra")
    void segnalePerRuolo() throws Exception {
        CanaleDiProva primo = pronto(banco);
        CanaleDiProva secondo = pronto(altroBanco);
        CanaleDiProva dellaOpt = pronto(opt);
        UUID richiesta = UUID.randomUUID();

        registro.consegna(List.of(segnale(Argomento.RICHIESTE, richiesta, Destinatari.ruolo(RuoloUtente.BANCO))));

        assertThat(primo.prossimo()).isEqualTo(new Messaggio("richieste", richiesta));
        assertThat(secondo.prossimo()).isEqualTo(new Messaggio("richieste", richiesta));
        assertThat(dellaOpt.arrivatiEntro(SILENZIO)).isEmpty();
    }

    @Test
    @DisplayName("Un segnale all'account raggiunge tutte le sue schede e nessun altro account")
    void segnalePerAccount() throws Exception {
        CanaleDiProva primaScheda = pronto(opt);
        CanaleDiProva secondaScheda = pronto(opt);
        CanaleDiProva estraneo = pronto(operatore);

        registro.consegna(List.of(segnale(Argomento.NOTIFICHE, null, Destinatari.account(opt.accountId()))));

        assertThat(primaScheda.prossimo()).isEqualTo(new Messaggio("notifiche", null));
        assertThat(secondaScheda.prossimo()).isEqualTo(new Messaggio("notifiche", null));
        assertThat(estraneo.arrivatiEntro(SILENZIO)).isEmpty();
    }

    @Test
    @DisplayName("Una connessione che è sia del ruolo sia tra gli account riceve il segnale una volta")
    void ruoloEAccountSenzaDoppioni() throws Exception {
        CanaleDiProva canale = pronto(banco);
        UUID richiesta = UUID.randomUUID();

        registro.consegna(List.of(segnale(Argomento.RICHIESTE, richiesta,
                Destinatari.ruolo(RuoloUtente.BANCO).e(Destinatari.account(banco.accountId())))));

        assertThat(canale.prossimo()).isEqualTo(new Messaggio("richieste", richiesta));
        assertThat(canale.arrivatiEntro(SILENZIO)).isEmpty();
    }

    @Test
    @DisplayName("Durante un invio i segnali si fondono: uno per argomento, senza id se le risorse sono diverse")
    void segnaliInAttesaFusi() throws Exception {
        CanaleDiProva canale = new CanaleDiProva().bloccato();
        registro.apri(banco, new MockHttpSession(), canale);
        canale.attendiScrittura();
        UUID prima = UUID.randomUUID();
        UUID seconda = UUID.randomUUID();
        UUID contatto = UUID.randomUUID();
        var bancoIntero = Destinatari.ruolo(RuoloUtente.BANCO);

        registro.consegna(List.of(segnale(Argomento.RICHIESTE, prima, bancoIntero),
                segnale(Argomento.CONTATTI, contatto, bancoIntero)));
        registro.consegna(List.of(segnale(Argomento.RICHIESTE, seconda, bancoIntero),
                segnale(Argomento.CONTATTI, contatto, bancoIntero)));
        canale.sblocca();

        assertThat(canale.prossimi(3)).containsExactly(Messaggio.PRONTO,
                new Messaggio("richieste", null), new Messaggio("contatti", contatto));
        assertThat(canale.arrivatiEntro(SILENZIO)).isEmpty();
    }

    @Test
    @DisplayName("Oltre 5 flussi nella stessa sessione il più vecchio riceve sostituito e si chiude")
    void limitePerSessione() throws Exception {
        HttpSession sessione = new MockHttpSession();
        List<CanaleDiProva> canali = new java.util.ArrayList<>();
        for (int i = 0; i < 6; i++) {
            CanaleDiProva canale = new CanaleDiProva();
            registro.apri(banco, sessione, canale);
            canali.add(canale);
        }

        assertThat(canali.getFirst().prossimi(2)).containsExactly(Messaggio.PRONTO, Messaggio.SOSTITUITO);
        assertThat(canali.getFirst().chiuso()).isTrue();
        assertThat(canali.subList(1, 6)).allMatch(CanaleDiProva::apertoAncora);
    }

    @Test
    @DisplayName("Oltre 10 flussi dello stesso account, in sessioni diverse, il più vecchio riceve sostituito")
    void limitePerAccount() throws Exception {
        List<CanaleDiProva> canali = new java.util.ArrayList<>();
        for (int i = 0; i < 11; i++) {
            CanaleDiProva canale = new CanaleDiProva();
            registro.apri(opt, new MockHttpSession(), canale);
            canali.add(canale);
        }

        assertThat(canali.getFirst().prossimi(2)).containsExactly(Messaggio.PRONTO, Messaggio.SOSTITUITO);
        assertThat(canali.getFirst().chiuso()).isTrue();
        assertThat(canali.subList(1, 11)).allMatch(CanaleDiProva::apertoAncora);
    }

    @Test
    @DisplayName("Il flusso sostituito riceve prima i segnali già in attesa, poi sostituito, e nient'altro")
    void segnaliPrimaDiSostituito() throws Exception {
        HttpSession sessione = new MockHttpSession();
        CanaleDiProva vecchio = new CanaleDiProva().bloccato();
        registro.apri(banco, sessione, vecchio);
        vecchio.attendiScrittura();
        UUID richiesta = UUID.randomUUID();
        registro.consegna(List.of(segnale(Argomento.RICHIESTE, richiesta, Destinatari.account(banco.accountId()))));
        for (int i = 0; i < 5; i++) {
            registro.apri(banco, sessione, new CanaleDiProva());
        }

        vecchio.sblocca();

        assertThat(vecchio.prossimi(3)).containsExactly(
                Messaggio.PRONTO, new Messaggio("richieste", richiesta), Messaggio.SOSTITUITO);
        assertThat(vecchio.chiuso()).isTrue();
        registro.battito();
        assertThat(vecchio.arrivatiEntro(SILENZIO)).isEmpty();
    }

    @Test
    @DisplayName("Oltre il massimo totale un nuovo flusso si rifiuta e quelli aperti restano")
    void limiteTotale() throws Exception {
        registro.stop();
        registro = registroConLimiti(5, 10, 2);
        CanaleDiProva primo = apri(banco);
        CanaleDiProva secondo = apri(opt);

        assertThat(registro.apri(operatore, new MockHttpSession(), new CanaleDiProva())).isEmpty();
        assertThat(primo.apertoAncora()).isTrue();
        assertThat(secondo.apertoAncora()).isTrue();
    }

    @Test
    @DisplayName("Un errore di rete toglie la connessione senza chiudere il flusso, che dopo l'errore chiude il server")
    void erroreDiRete() throws Exception {
        registro = registroConLimiti(5, 10, 1);
        CanaleDiProva rotto = new CanaleDiProva().guasto();
        registro.apri(banco, new MockHttpSession(), rotto);
        rotto.attendiScrittura();

        CanaleDiProva nuovo = apriQuandoLibero(banco);
        assertThat(nuovo.prossimo()).isEqualTo(Messaggio.PRONTO);
        registro.consegna(List.of(segnale(Argomento.RICHIESTE, null, Destinatari.account(banco.accountId()))));

        assertThat(nuovo.prossimo()).isEqualTo(new Messaggio("richieste", null));
        assertThat(rotto.arrivatiEntro(SILENZIO)).isEmpty();
        assertThat(rotto.scritture()).isEqualTo(1);
        assertThat(rotto.apertoAncora()).isTrue();
    }

    @Test
    @DisplayName("Un errore di scrittura che non è di rete toglie la connessione e chiude il flusso")
    void erroreDellApplicazione() throws Exception {
        CanaleDiProva difettoso = new CanaleDiProva().difettoso();
        registro.apri(banco, new MockHttpSession(), difettoso);

        assertThat(difettoso.chiuso()).isTrue();
        CanaleDiProva nuovo = pronto(banco);
        registro.consegna(List.of(segnale(Argomento.RICHIESTE, null, Destinatari.account(banco.accountId()))));
        assertThat(nuovo.prossimo()).isEqualTo(new Messaggio("richieste", null));
        assertThat(difettoso.scritture()).isEqualTo(1);
    }

    @Test
    @DisplayName("Il battito chiude i flussi delle sessioni scadute in memoria e tiene vivi gli altri")
    void battito() throws Exception {
        MockHttpSession scaduta = new MockHttpSession();
        when(controllo.scaduta(any())).thenAnswer(invocazione -> invocazione.getArgument(0) == scaduta);
        CanaleDiProva vivo = pronto(banco);
        CanaleDiProva dellaSessioneScaduta = new CanaleDiProva();
        registro.apri(opt, scaduta, dellaSessioneScaduta);

        registro.battito();

        assertThat(vivo.prossimo()).isEqualTo(Messaggio.BATTITO);
        assertThat(dellaSessioneScaduta.chiuso()).isTrue();
    }

    @Test
    @DisplayName("Fine della sessione: si chiudono i suoi flussi, anche dopo un cambio di identificativo")
    void fineSessione() throws Exception {
        MockHttpSession sessione = new MockHttpSession();
        CanaleDiProva dellaSessione = new CanaleDiProva();
        registro.apri(banco, sessione, dellaSessione);
        CanaleDiProva altraSessione = pronto(banco);
        sessione.changeSessionId();

        registro.chiudiSessione(sessione.getId());

        assertThat(dellaSessione.chiuso()).isTrue();
        assertThat(altraSessione.apertoAncora()).isTrue();
    }

    @Test
    @DisplayName("Revoca o cambio delle credenziali: si chiudono tutti i flussi dell'account e solo quelli")
    void chiusuraPerAccount() throws Exception {
        CanaleDiProva primo = pronto(opt);
        CanaleDiProva secondo = pronto(opt);
        CanaleDiProva altro = pronto(banco);

        registro.chiudiAccount(opt.accountId());

        assertThat(primo.chiuso()).isTrue();
        assertThat(secondo.chiuso()).isTrue();
        assertThat(altro.apertoAncora()).isTrue();
    }

    @Test
    @DisplayName("Allo spegnimento si chiudono i flussi e non se ne aprono altri")
    void spegnimento() throws Exception {
        CanaleDiProva aperto = pronto(banco);

        registro.stop();

        assertThat(aperto.chiuso()).isTrue();
        assertThat(registro.isRunning()).isFalse();
        assertThat(registro.apri(opt, new MockHttpSession(), new CanaleDiProva())).isEmpty();
    }

    @Test
    @DisplayName("Riavviato dopo una pausa del contesto, il registro riapre i flussi e consegna di nuovo")
    void riavvioDopoLaPausa() throws Exception {
        registro.stop();
        registro.start();

        CanaleDiProva canale = pronto(banco);
        registro.consegna(List.of(segnale(Argomento.NOTIFICHE, null, Destinatari.account(banco.accountId()))));

        assertThat(canale.prossimo()).isEqualTo(new Messaggio("notifiche", null));
    }

    private RegistroConnessioni registroConLimiti(int perSessione, int perAccount, int totale) {
        RegistroConnessioni nuovo = new RegistroConnessioni(controllo, perSessione, perAccount, totale);
        nuovo.start();
        return nuovo;
    }

    private CanaleDiProva apri(IdentitaAutenticata identita) {
        CanaleDiProva canale = new CanaleDiProva();
        assertThat(registro.apri(identita, new MockHttpSession(), canale)).isPresent();
        return canale;
    }

    /** Apre appena il registro ha di nuovo posto, cioè quando la connessione guasta lo ha lasciato. */
    private CanaleDiProva apriQuandoLibero(IdentitaAutenticata identita) {
        CanaleDiProva canale = new CanaleDiProva();
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
            while (registro.apri(identita, new MockHttpSession(), canale).isEmpty()) {
                Thread.onSpinWait();
            }
        }, "La connessione guasta non ha lasciato il registro");
        return canale;
    }

    /** Connessione aperta che ha già ricevuto {@code pronto}. */
    private CanaleDiProva pronto(IdentitaAutenticata identita) throws InterruptedException {
        CanaleDiProva canale = apri(identita);
        assertThat(canale.prossimo()).isEqualTo(Messaggio.PRONTO);
        return canale;
    }

    private static Segnalazione segnale(Argomento argomento, UUID id, Destinatari destinatari) {
        return new Segnalazione(argomento, id, destinatari);
    }
}
