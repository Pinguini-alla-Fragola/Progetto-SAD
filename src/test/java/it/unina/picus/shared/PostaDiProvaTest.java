package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.test.context.TestContext;

/**
 * Una consegna iniziata in un test e finita dopo l'azzeramento non deve comparire negli elenchi del test
 * successivo. L'ordine si fissa con due latch: il lavoratore entra nell'invio e si ferma, il test esegue
 * {@code afterTestMethod} e {@code beforeTestMethod} sullo stesso bean, poi lascia finire l'invio.
 */
@Tag("unit")
@DisplayName("Posta di prova: le consegne a cavallo dell'azzeramento non passano al test successivo")
class PostaDiProvaTest {

    private static final String PRECEDENTE = "precedente@picus.test";
    private static final String SUCCESSIVO = "successivo@picus.test";

    private final PostaDiProva posta = new PostaDiProva();
    private final PostaDiProva.Azzeramento azzeramento = new PostaDiProva.Azzeramento();
    private final StaticApplicationContext contesto = new StaticApplicationContext();
    private final TestContext test = mock(TestContext.class);

    private final CountDownLatch entrato = new CountDownLatch(1);
    private final CountDownLatch rilascio = new CountDownLatch(1);

    @BeforeEach
    void prepara() {
        contesto.getBeanFactory().registerSingleton("postaDiProva", posta);
        contesto.refresh();
        when(test.hasApplicationContext()).thenReturn(true);
        when(test.getApplicationContext()).thenReturn(contesto);
    }

    @AfterEach
    void chiudi() {
        rilascio.countDown();
        contesto.close();
    }

    @Test
    @DisplayName("Consegna riuscita dopo il cambio di test: nessuna traccia negli elenchi")
    void consegnaRiuscitaDopoIlCambioDiTest() throws Exception {
        posta.prima(email -> fermaNellInvio());
        Thread lavoratore = Thread.ofVirtual().start(() -> posta.inviaLinkAttivazione(PRECEDENTE, "Nome", "token"));
        assertThat(entrato.await(5, TimeUnit.SECONDS)).as("il lavoratore è entrato nell'invio").isTrue();

        azzeramento.afterTestMethod(test);
        azzeramento.beforeTestMethod(test);
        rilascio.countDown();
        lavoratore.join(5_000);

        assertThat(lavoratore.isAlive()).as("l'invio è terminato").isFalse();
        assertThat(posta.attivazioniConsegnate(PRECEDENTE)).as("consegnate").isEmpty();
        assertThat(posta.attivazioniTentate()).as("tentate").isEmpty();
    }

    @Test
    @DisplayName("Consegna rifiutata dopo il cambio di test: nessuna traccia negli elenchi")
    void consegnaRifiutataDopoIlCambioDiTest() throws Exception {
        posta.prima(email -> {
            fermaNellInvio();
            throw new IllegalStateException("SMTP guasto (prova)");
        });
        Thread lavoratore = Thread.ofVirtual().start(() -> {
            try {
                posta.inviaLinkAttivazione(PRECEDENTE, "Nome", "token");
            } catch (IllegalStateException atteso) {
                // Il rifiuto è quello simulato: qui conta solo dove finisce l'email.
            }
        });
        assertThat(entrato.await(5, TimeUnit.SECONDS)).as("il lavoratore è entrato nell'invio").isTrue();

        azzeramento.afterTestMethod(test);
        azzeramento.beforeTestMethod(test);
        rilascio.countDown();
        lavoratore.join(5_000);

        assertThat(lavoratore.isAlive()).as("l'invio è terminato").isFalse();
        assertThat(posta.attivazioniRifiutate(PRECEDENTE)).as("rifiutate").isEmpty();
        assertThat(posta.attivazioniTentate()).as("tentate").isEmpty();
    }

    @Test
    @DisplayName("Gli invii del test successivo si registrano come sempre")
    void inviiDelTestSuccessivo() throws Exception {
        posta.prima(email -> fermaNellInvio());
        Thread lavoratore = Thread.ofVirtual().start(() -> posta.inviaLinkAttivazione(PRECEDENTE, "Nome", "token"));
        assertThat(entrato.await(5, TimeUnit.SECONDS)).isTrue();
        azzeramento.afterTestMethod(test);
        azzeramento.beforeTestMethod(test);

        posta.inviaLinkAttivazione(SUCCESSIVO, "Nome", "token-nuovo");
        rilascio.countDown();
        lavoratore.join(5_000);

        assertThat(posta.attivazioniConsegnate(SUCCESSIVO)).extracting(PostaDiProva.Email::token)
                .containsExactly("token-nuovo");
        assertThat(posta.attivazioniTentate()).extracting(PostaDiProva.Email::destinatario)
                .containsExactly(SUCCESSIVO);
    }

    private void fermaNellInvio() throws InterruptedException {
        entrato.countDown();
        assertThat(rilascio.await(5, TimeUnit.SECONDS)).as("il test rilascia l'invio").isTrue();
    }
}
