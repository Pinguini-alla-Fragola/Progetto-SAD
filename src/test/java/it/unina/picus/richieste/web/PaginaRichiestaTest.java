package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.ui.ExtendedModelMap;

import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;
import it.unina.picus.richieste.interno.applicazione.ServizioVistaPratica.VistaPratica;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.NomiAccountApi;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;

@Tag("unit")
@DisplayName("Modello della pagina di una richiesta")
class PaginaRichiestaTest {
    private static final Instant INVIO = Instant.parse("2026-11-01T09:00:00Z");
    private static final UUID RICHIESTA = UUID.randomUUID();
    private static final IdentitaAutenticata BANCO = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);
    private static final IdentitaAutenticata OPT = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPT);

    private final ConsultazioneCatalogoApi catalogo = mock(ConsultazioneCatalogoApi.class);
    private final UtenzeApi utenze = mock(UtenzeApi.class);

    @BeforeEach
    void nomiNonRisolti() {
        when(catalogo.cercaComune(any())).thenReturn(Optional.empty());
        when(utenze.cercaAccount(any())).thenReturn(Optional.empty());
    }

    @Test
    void laOptTitolareHaLaSuaPagina() {
        var modello = new ExtendedModelMap();

        assertThat(pagina(INVIO).componi(vista(true), OPT, "mie", modello)).isEqualTo("richieste/dettaglio-titolare");
        assertThat(modello).containsEntry("vistaTitolare", true).containsEntry("banco", false)
                .containsEntry("dashboard", "/opt/dashboard?vista=mie#richieste").doesNotContainKey("contatti");
    }

    @Test
    void ilBancoVedeGliErogatoriSeLoStatoLoConsente() {
        var modello = new ExtendedModelMap();

        assertThat(pagina(INVIO).componi(vista(true), BANCO, "coda", modello)).isEqualTo("richieste/dettaglio");
        assertThat(modello).containsEntry("banco", true).containsEntry("mostraErogatori", true)
                .containsEntry("richiestaId", RICHIESTA).containsKey("contatti");

        var senzaErogatori = new ExtendedModelMap();
        pagina(INVIO).componi(vista(false), BANCO, "coda", senzaErogatori);
        assertThat(senzaErogatori).containsEntry("mostraErogatori", false);
    }

    @Test
    void improntaUgualeConGliStessiDatiAncheUnAltroGiorno() {
        assertThat(impronta(INVIO, "coda")).isEqualTo(impronta(INVIO.plusSeconds(3 * 86_400), "coda"))
                .isNotEqualTo(impronta(INVIO, "archivio"));
    }

    private Object impronta(Instant adesso, String provenienza) {
        var modello = new ExtendedModelMap();
        pagina(adesso).componi(vista(true), BANCO, provenienza, modello);
        return modello.get("impronta");
    }

    private PaginaRichiesta pagina(Instant adesso) {
        return new PaginaRichiesta(catalogo, utenze, mock(NomiAccountApi.class), Clock.fixed(adesso, ZoneOffset.UTC));
    }

    private static VistaPratica vista(boolean candidatiConsultabili) {
        var sintesi = new RichiestaSintesi(RICHIESTA, INVIO, 1L, "Accoglienza e ascolto", StatoRichiesta.CREATA,
                "Creata", false, 0);
        var dettaglio = new RichiestaDettaglio(sintesi, OPT.accountId(), TipoDestinatario.PERSONA, "napoli",
                "Descrizione sintetica", null, null, null, null, null, null);
        return new VistaPratica(dettaglio, List.of(), Set.of(), null, 0, null, null, false, true,
                candidatiConsultabili, false, null);
    }
}
