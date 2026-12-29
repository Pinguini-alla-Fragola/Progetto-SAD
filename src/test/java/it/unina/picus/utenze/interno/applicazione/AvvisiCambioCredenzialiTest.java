package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;


/* Avvisi dopo un cambio delle credenziali (SEC-111): invio al titolare e nessun effetto di un errore SMTP. */
@Tag("unit")
@DisplayName("Avvisi per email dopo un cambio delle credenziali")
@ExtendWith(OutputCaptureExtension.class)
class AvvisiCambioCredenzialiTest {

    @Test
    @DisplayName("L'avviso va all'indirizzo dell'evento, con il tipo di cambio")
    void inviaAlTitolare() {
        PostaFinta posta = new PostaFinta(null);

        new AvvisiCambioCredenziali(posta, Runnable::run).avvisa(
                new CambioCredenziali("opt@picus.test", AvvisoSicurezza.PASSKEY_AGGIUNTA));

        assertThat(posta.inviati).containsExactly("opt@picus.test|PASSKEY_AGGIUNTA");
    }

    @Test
    @DisplayName("Un errore di invio non risale all'operazione e il log non riporta l'indirizzo")
    void erroreDiInvioNonRisale(CapturedOutput log) {
        PostaFinta posta = new PostaFinta(new IllegalStateException("SMTP non disponibile"));

        assertThatCode(() -> new AvvisiCambioCredenziali(posta, Runnable::run).avvisa(
                new CambioCredenziali("riservata@picus.test", AvvisoSicurezza.EMAIL_CAMBIATA)))
                .doesNotThrowAnyException();

        assertThat(log.getOut()).contains("Avviso di sicurezza non inviato (avviso=EMAIL_CAMBIATA")
                .doesNotContain("riservata@picus.test");
    }

    @Test
    @DisplayName("Con la posta ferma l'operazione non aspetta; alla chiusura l'avviso accodato parte")
    void postaLentaInSecondoPiano() throws Exception {
        CountDownLatch iniziato = new CountDownLatch(1);
        CountDownLatch sblocco = new CountDownLatch(1);
        PostaFinta posta = new PostaFinta(null) {
            @Override
            public void inviaAvvisoSicurezza(String emailDestinatario, AvvisoSicurezza avviso) {
                iniziato.countDown();
                try {
                    sblocco.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                super.inviaAvvisoSicurezza(emailDestinatario, avviso);
            }
        };
        AvvisiCambioCredenziali avvisi = new AvvisiCambioCredenziali(posta);

        avvisi.avvisa(new CambioCredenziali("opt@picus.test", AvvisoSicurezza.PASSKEY_RIMOSSA));

        assertThat(iniziato.await(5, TimeUnit.SECONDS)).as("invio cominciato").isTrue();
        assertThat(posta.inviati).as("avvisa è tornato con la posta ancora ferma").isEmpty();
        sblocco.countDown();
        avvisi.chiudi();
        assertThat(posta.inviati).containsExactly("opt@picus.test|PASSKEY_RIMOSSA");
    }

    /** Fake manuale della posta: registra gli avvisi o lancia l'errore indicato. */
    private static class PostaFinta implements InvioEmail {
        final List<String> inviati = new ArrayList<>();
        private final RuntimeException errore;

        PostaFinta(RuntimeException errore) {
            this.errore = errore;
        }

        @Override
        public void inviaLinkAttivazione(String emailDestinatario, String nomeDestinatario, String tokenInChiaro) {
            throw new AssertionError("gli avvisi non inviano link di attivazione");
        }

        @Override
        public void inviaLinkResetPassword(String emailDestinatario, String nomeDestinatario, String tokenInChiaro) {
            throw new AssertionError("gli avvisi non inviano link di recupero");
        }

        @Override
        public void inviaAvvisoSicurezza(String emailDestinatario, AvvisoSicurezza avviso) {
            if (errore != null) {
                throw errore;
            }
            inviati.add(emailDestinatario + "|" + avviso);
        }
    }
}
