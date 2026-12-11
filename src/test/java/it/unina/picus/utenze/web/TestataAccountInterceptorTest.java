package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.ModelAndView;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.PreferenzeAccount;
import it.unina.picus.utenze.interno.applicazione.PreferenzeAccount.Intestazione;
import it.unina.picus.utenze.interno.dominio.AspettoInterfaccia;
import it.unina.picus.utenze.interno.dominio.TemaInterfaccia;

/**
 * Test di unità della #381 sull'intercettore che porta il menu dell'account, con tema e aspetto, in ogni pagina
 * dell'area riservata (story #378, criteri 1 e 4: il tema si applica già al caricamento della pagina).
 *
 * Il servizio delle preferenze è un mock e la richiesta è simulata. Classi di equivalenza sulla vista (pagina intera,
 * redirect, frammento, nessuna vista, pagina di errore), sull'identità (verificata dalla sessione, assente, oggetto
 * di altro tipo) e sull'account (esistente, non più esistente, lettura che fallisce). Si verifica anche che la
 * testata costi una sola lettura e che una pagina senza testata non ne faccia nessuna.
 */
@ExtendWith(MockitoExtension.class)
@Tag("task-381")
@Tag("unit")
@DisplayName("#381 Menu dell'account aggiunto alle pagine")
class TestataAccountInterceptorTest {

    private static final UUID ACCOUNT = UUID.fromString("2f4e6a8c-1b3d-4f5a-9c7e-0d2b4f6a8c1e");

    @Mock
    private PreferenzeAccount preferenze;

    private TestataAccountInterceptor intercettore;
    private MockHttpServletRequest richiesta;

    @BeforeEach
    void crea() {
        intercettore = new TestataAccountInterceptor(preferenze);
        richiesta = new MockHttpServletRequest("GET", "/banco/dashboard");
    }

    @Test
    @DisplayName("Una pagina di un account verificato riceve il menu con tema e aspetto scelti, con una sola lettura")
    void paginaConTestata() {
        verificato(RuoloUtente.BANCO);
        when(preferenze.intestazione(ACCOUNT)).thenReturn(Optional.of(intestazione()));
        ModelAndView vista = new ModelAndView("banco/dashboard");

        intercettore.postHandle(richiesta, new MockHttpServletResponse(), new Object(), vista);

        assertThat(vista.getModel()).containsKey(TestataAccountInterceptor.ATTRIBUTO);
        TestataAccount testata = (TestataAccount) vista.getModel().get("testataAccount");
        assertThat(testata.nome()).isEqualTo("Banco Napoli");
        assertThat(testata.tema()).isEqualTo("BANCO_ALIMENTARE");
        assertThat(testata.aspetto()).isEqualTo("AUTOMATICO");
        verify(preferenze).intestazione(ACCOUNT);
        verifyNoMoreInteractions(preferenze);
    }

    @ParameterizedTest(name = "«{0}»")
    @ValueSource(strings = {"redirect:/banco/dashboard", "redirect:/login?logout",
        "fragments/azioni-testata :: azioni", "richieste/dettaglio :: corpo"})
    @DisplayName("Redirect e frammenti non hanno testata: nessuna lettura e nessun attributo")
    void senzaTestata(String nomeVista) {
        verificato(RuoloUtente.OPT);
        ModelAndView vista = new ModelAndView(nomeVista);

        intercettore.postHandle(richiesta, new MockHttpServletResponse(), new Object(), vista);

        assertThat(vista.getModel()).doesNotContainKey(TestataAccountInterceptor.ATTRIBUTO);
        verifyNoInteractions(preferenze);
    }

    @Test
    @DisplayName("Una risposta senza vista, come quella di un'API, resta com'è")
    void senzaVista() {
        verificato(RuoloUtente.OPT);

        assertThatNoException().isThrownBy(() ->
            intercettore.postHandle(richiesta, new MockHttpServletResponse(), new Object(), null));
        verifyNoInteractions(preferenze);
    }

    @Test
    @DisplayName("Una vista senza nome non ha testata")
    void vistaSenzaNome() {
        verificato(RuoloUtente.OPT);
        ModelAndView vista = new ModelAndView();

        intercettore.postHandle(richiesta, new MockHttpServletResponse(), new Object(), vista);

        assertThat(vista.getModel()).isEmpty();
        verifyNoInteractions(preferenze);
    }

    @Test
    @DisplayName("Senza un account verificato dalla sessione la pagina resta senza menu e con i colori predefiniti")
    void senzaIdentita() {
        ModelAndView vista = new ModelAndView("login");

        intercettore.postHandle(richiesta, new MockHttpServletResponse(), new Object(), vista);

        assertThat(vista.getModel()).isEmpty();
        verifyNoInteractions(preferenze);
    }

    @Test
    @DisplayName("Un attributo che non è un'identità verificata non apre la testata di nessun account")
    void identitaNonVerificata() {
        richiesta.setAttribute(IdentitaResolver.ATTRIBUTO_IDENTITA, ACCOUNT.toString());
        ModelAndView vista = new ModelAndView("banco/dashboard");

        intercettore.postHandle(richiesta, new MockHttpServletResponse(), new Object(), vista);

        assertThat(vista.getModel()).isEmpty();
        verifyNoInteractions(preferenze);
    }

    @Test
    @DisplayName("Se l'account non esiste più la pagina resta senza menu")
    void accountRimosso() {
        verificato(RuoloUtente.OPERATORE);
        when(preferenze.intestazione(ACCOUNT)).thenReturn(Optional.empty());
        ModelAndView vista = new ModelAndView("operatore/dashboard");

        intercettore.postHandle(richiesta, new MockHttpServletResponse(), new Object(), vista);

        assertThat(vista.getModel()).doesNotContainKey(TestataAccountInterceptor.ATTRIBUTO);
    }

    @Test
    @DisplayName("La pagina di errore prende il tema dell'account quando può leggerlo")
    void paginaDiErroreConTema() {
        verificato(RuoloUtente.BANCO);
        when(preferenze.intestazione(ACCOUNT)).thenReturn(Optional.of(intestazione()));
        ModelAndView vista = new ModelAndView("error");

        intercettore.postHandle(richiesta, new MockHttpServletResponse(), new Object(), vista);

        assertThat(((TestataAccount) vista.getModel().get("testataAccount")).tema()).isEqualTo("BANCO_ALIMENTARE");
    }

    @Test
    @DisplayName("Se la lettura fallisce, la pagina di errore non fallisce a sua volta: resta con i colori predefiniti")
    void paginaDiErroreSenzaLettura() {
        verificato(RuoloUtente.BANCO);
        when(preferenze.intestazione(ACCOUNT)).thenThrow(new IllegalStateException("database non raggiungibile"));
        ModelAndView vista = new ModelAndView("error");

        assertThatNoException().isThrownBy(() ->
            intercettore.postHandle(richiesta, new MockHttpServletResponse(), new Object(), vista));
        assertThat(vista.getModel()).doesNotContainKey(TestataAccountInterceptor.ATTRIBUTO);
    }

    @Test
    @DisplayName("Su una pagina normale un errore di lettura non viene nascosto")
    void paginaNormaleConErrore() {
        verificato(RuoloUtente.BANCO);
        when(preferenze.intestazione(ACCOUNT)).thenThrow(new IllegalStateException("database non raggiungibile"));
        ModelAndView vista = new ModelAndView("banco/dashboard");

        assertThatThrownBy(() -> intercettore.postHandle(richiesta, new MockHttpServletResponse(), new Object(), vista))
            .isInstanceOf(IllegalStateException.class);
    }

    private void verificato(RuoloUtente ruolo) {
        richiesta.setAttribute(IdentitaResolver.ATTRIBUTO_IDENTITA, new IdentitaAutenticata(ACCOUNT, ruolo));
    }

    private static Intestazione intestazione() {
        return new Intestazione(ACCOUNT, "Banco Napoli", RuoloUtente.BANCO, TemaInterfaccia.BANCO_ALIMENTARE,
            AspettoInterfaccia.AUTOMATICO, null);
    }
}
