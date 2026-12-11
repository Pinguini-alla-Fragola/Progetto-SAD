package it.unina.picus.comunicazioni.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.CategoriaNotifica;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;

/**
 * Test di unità della #385 sul catalogo delle notifiche (story #382, criteri 3 e 6 e tabella del catalogo).
 *
 * Il catalogo è chiuso: sono notifiche soltanto i tipi della tabella della #382 più le proposte di appuntamento
 * introdotte dalla #398, ognuno con un solo filtro. La risposta arrivata dopo il ritiro del contatto resta una nota
 * del contatto. Non esiste un tipo per le nuove richieste in coda, per l'avviso email non consegnato né per la
 * singola scheda trimestrale: con un catalogo chiuso questi eventi non possono diventare notifiche.
 */
@Tag("task-385")
@Tag("unit")
@DisplayName("#385 Catalogo delle notifiche e filtri")
class CatalogoNotificheTest {

    /** Filtro atteso per ogni tipo notificabile, dalla tabella della #382 e dalla #398. */
    private static final Map<TipoAvviso, CategoriaNotifica> CATALOGO = Map.ofEntries(
        Map.entry(TipoAvviso.RICHIESTA_ANNULLATA, CategoriaNotifica.RICHIESTE),
        Map.entry(TipoAvviso.RICHIESTA_RIFIUTATA, CategoriaNotifica.RICHIESTE),
        Map.entry(TipoAvviso.ACCORDO_CONFERMATO, CategoriaNotifica.RICHIESTE),
        Map.entry(TipoAvviso.PROPOSTA_APPUNTAMENTO, CategoriaNotifica.RICHIESTE),
        Map.entry(TipoAvviso.PROPOSTA_ACCETTATA, CategoriaNotifica.RICHIESTE),
        Map.entry(TipoAvviso.RISPOSTA_DISPONIBILE, CategoriaNotifica.DISPONIBILITA),
        Map.entry(TipoAvviso.RISPOSTA_NON_DISPONIBILE, CategoriaNotifica.DISPONIBILITA),
        Map.entry(TipoAvviso.RICHIESTA_DISPONIBILITA, CategoriaNotifica.DISPONIBILITA),
        Map.entry(TipoAvviso.CONTATTO_RITIRATO, CategoriaNotifica.DISPONIBILITA),
        Map.entry(TipoAvviso.COMUNICAZIONE_RICEVUTA, CategoriaNotifica.COMUNICAZIONI),
        Map.entry(TipoAvviso.PROMEMORIA_RICEVUTO, CategoriaNotifica.COMUNICAZIONI),
        Map.entry(TipoAvviso.SCHEDE_TRIMESTRE_COMPLETE, CategoriaNotifica.MONITORAGGIO));

    @ParameterizedTest(name = "{0}")
    @EnumSource(TipoAvviso.class)
    @DisplayName("Ogni tipo ha il filtro del catalogo, oppure nessuno se non è una notifica")
    void filtroDiOgniTipo(TipoAvviso tipo) {
        assertThat(tipo.categoria()).isEqualTo(Optional.ofNullable(CATALOGO.get(tipo)));
    }

    @Test
    @DisplayName("Il catalogo è chiuso: notificabili sono esattamente i tipi della tabella")
    void catalogoChiuso() {
        assertThat(TipoAvviso.notificabili()).containsExactlyInAnyOrderElementsOf(CATALOGO.keySet());
    }

    @Test
    @DisplayName("La risposta arrivata dopo il ritiro del contatto non è una notifica")
    void rispostaTardivaEsclusa() {
        assertThat(TipoAvviso.RISPOSTA_TARDIVA.categoria()).isEmpty();
        assertThat(TipoAvviso.notificabili()).doesNotContain(TipoAvviso.RISPOSTA_TARDIVA);
        for (CategoriaNotifica categoria : CategoriaNotifica.values()) {
            assertThat(categoria.tipi()).doesNotContain(TipoAvviso.RISPOSTA_TARDIVA);
        }
    }

    @Test
    @DisplayName("I quattro filtri della #382 si dividono i tipi notificabili senza sovrapporsi né lasciarne fuori")
    void partizioneDeiFiltri() {
        assertThat(CategoriaNotifica.values()).containsExactly(CategoriaNotifica.RICHIESTE,
            CategoriaNotifica.DISPONIBILITA, CategoriaNotifica.COMUNICAZIONI, CategoriaNotifica.MONITORAGGIO);
        Set<TipoAvviso> unione = EnumSet.noneOf(TipoAvviso.class);
        int somma = 0;
        for (CategoriaNotifica categoria : CategoriaNotifica.values()) {
            assertThat(categoria.tipi()).as("tipi di %s", categoria).isNotEmpty();
            unione.addAll(categoria.tipi());
            somma += categoria.tipi().size();
        }
        assertThat(unione).isEqualTo(TipoAvviso.notificabili());
        assertThat(somma).as("nessun tipo in due filtri").isEqualTo(unione.size());
    }

    @Test
    @DisplayName("Ogni filtro contiene i tipi della sua colonna del catalogo")
    void tipiPerFiltro() {
        assertThat(CategoriaNotifica.RICHIESTE.tipi()).containsExactlyInAnyOrder(TipoAvviso.RICHIESTA_ANNULLATA,
            TipoAvviso.RICHIESTA_RIFIUTATA, TipoAvviso.ACCORDO_CONFERMATO, TipoAvviso.PROPOSTA_APPUNTAMENTO,
            TipoAvviso.PROPOSTA_ACCETTATA);
        assertThat(CategoriaNotifica.DISPONIBILITA.tipi()).containsExactlyInAnyOrder(
            TipoAvviso.RISPOSTA_DISPONIBILE, TipoAvviso.RISPOSTA_NON_DISPONIBILE,
            TipoAvviso.RICHIESTA_DISPONIBILITA, TipoAvviso.CONTATTO_RITIRATO);
        assertThat(CategoriaNotifica.COMUNICAZIONI.tipi()).containsExactlyInAnyOrder(
            TipoAvviso.COMUNICAZIONE_RICEVUTA, TipoAvviso.PROMEMORIA_RICEVUTO);
        assertThat(CategoriaNotifica.MONITORAGGIO.tipi()).containsExactly(TipoAvviso.SCHEDE_TRIMESTRE_COMPLETE);
    }

    @Test
    @DisplayName("Gli insiemi restituiti sono nuovi a ogni chiamata: cambiarli non cambia il catalogo")
    void insiemiIndipendenti() {
        TipoAvviso.notificabili().clear();
        CategoriaNotifica.RICHIESTE.tipi().clear();

        assertThat(TipoAvviso.notificabili()).hasSize(CATALOGO.size());
        assertThat(CategoriaNotifica.RICHIESTE.tipi()).hasSize(5);
    }
}
