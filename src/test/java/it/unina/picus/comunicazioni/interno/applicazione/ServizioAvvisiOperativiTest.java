package it.unina.picus.comunicazioni.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi.DestinatarioMisura;
import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi.RichiestaAnnullata;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.AvvisoOperativo;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import it.unina.picus.comunicazioni.api.DestinatariAvvisi;
import it.unina.picus.comunicazioni.api.RiferimentoPratica;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAvvisi;
import it.unina.picus.shared.AccessoNegatoException;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;

/** Regole degli avvisi operativi verificate senza database. */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("Servizio degli avvisi operativi")
class ServizioAvvisiOperativiTest {

    private static final Instant ORA = Instant.parse("2026-11-22T10:00:00Z");

    @Mock
    private ArchivioAvvisi archivio;
    @Mock
    private DestinatariAvvisi destinatari;
    @Mock
    private UtenzeApi utenze;

    private ServizioAvvisiOperativi servizio;
    private final UUID richiesta = UUID.randomUUID();
    private final UUID contatto = UUID.randomUUID();
    private final UUID destinatario = UUID.randomUUID();
    private final RiferimentoPratica pratica = new RiferimentoPratica(richiesta, "Misura sintetica", "A000");

    @BeforeEach
    void crea() {
        servizio = new ServizioAvvisiOperativi(archivio, Clock.fixed(ORA, ZoneOffset.UTC), destinatari, utenze,
                mock(SegnalazioniApi.class));
    }

    @Test
    @DisplayName("L'avviso di disponibilità coerente con il contatto si registra con l'istante del server")
    void disponibilitaCoerente() {
        when(destinatari.riferimento(richiesta, contatto, destinatario)).thenReturn(Optional.of(pratica));

        servizio.avvisaDisponibilita(richiesta, contatto, destinatario);

        verify(archivio).registraDisponibilita(pratica, contatto, destinatario, ORA);
    }

    @Test
    @DisplayName("Un riferimento mancante è rifiutato prima di consultare il contatto")
    void riferimentoMancante() {
        assertThatThrownBy(() -> servizio.avvisaDisponibilita(richiesta, null, destinatario))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Riferimenti dell'avviso obbligatori");
        verifyNoInteractions(destinatari, archivio);
    }

    @Test
    @DisplayName("Riferimenti non coerenti con il contatto non producono avvisi")
    void riferimentiIncoerenti() {
        when(destinatari.riferimento(richiesta, contatto, destinatario)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> servizio.avvisaDisponibilita(richiesta, contatto, destinatario))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Riferimenti dell'avviso non coerenti con il contatto");
        verifyNoInteractions(archivio);
    }

    @Test
    @DisplayName("L'annullamento registra un avviso per ogni destinatario con lo stesso istante")
    void annullamentoPerOgniDestinatario() {
        var annullata = new RichiestaAnnullata(richiesta, "Misura sintetica", "A000", DestinatarioMisura.PERSONA,
                ORA.minusSeconds(3600), UUID.randomUUID(), null);
        var altro = UUID.randomUUID();
        var coinvolti = new LinkedHashSet<UUID>(List.of(destinatario, altro));

        servizio.avvisaAnnullamento(annullata, coinvolti);

        verify(archivio).registraAnnullamento(annullata, destinatario, ORA);
        verify(archivio).registraAnnullamento(annullata, altro, ORA);
    }

    @Test
    @DisplayName("L'elenco contiene i soli avvisi dell'account autenticato")
    void elencoDellAccount() {
        var avviso = new AvvisoOperativo(UUID.randomUUID(), TipoAvviso.RICHIESTA_DISPONIBILITA, richiesta, contatto,
                ORA, null, null);
        when(archivio.elencoPer(destinatario)).thenReturn(List.of(avviso));

        var elenco = servizio.elencoAvvisiOperativi(new IdentitaAutenticata(destinatario, RuoloUtente.OPT));

        assertThat(elenco).containsExactly(avviso);
    }

    @Test
    @DisplayName("Senza identità verificata l'elenco è negato")
    void elencoSenzaIdentita() {
        assertThatThrownBy(() -> servizio.elencoAvvisiOperativi(new IdentitaAutenticata(destinatario, null)))
                .isInstanceOf(AccessoNegatoException.class)
                .hasMessage("Identità verificata obbligatoria");
        verifyNoInteractions(archivio);
    }
}
