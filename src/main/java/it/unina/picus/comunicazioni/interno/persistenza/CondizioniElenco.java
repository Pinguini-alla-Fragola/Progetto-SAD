package it.unina.picus.comunicazioni.interno.persistenza;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import it.unina.picus.comunicazioni.interno.dominio.FiltroComunicazioni;
import it.unina.picus.comunicazioni.interno.dominio.FiltroComunicazioni.FiltroAllegati;
import it.unina.picus.comunicazioni.interno.dominio.FiltroComunicazioni.FiltroGenere;
import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

/**
 * Traduce i filtri degli elenchi in predicati JPA Criteria, condivisi dalla pagina e dal conteggio.
 * I valori cercati rimangono separati dalla struttura della query. Nella ricerca testuale, anche i caratteri
 * speciali di {@code like} vengono cercati alla lettera.
 */
final class CondizioniElenco {

    private static final char ESCAPE_LIKE = '!';

    private final CriteriaBuilder criteri;
    private final FiltroComunicazioni filtro;

    CondizioniElenco(CriteriaBuilder criteri, FiltroComunicazioni filtro) {
        this.criteri = criteri;
        this.filtro = filtro;
    }

    /** Aggiunge alla query la radice delle comunicazioni e i filtri dell'elenco delle inviate. */
    Root<ComunicazioneJpa> perInviate(CriteriaQuery<?> query) {
        Root<ComunicazioneJpa> comunicazione = query.from(ComunicazioneJpa.class);
        query.where(comuni(query, comunicazione));
        return comunicazione;
    }

    /** Collega alla query le comunicazioni del solo account destinatario e applica il filtro sulla conferma. */
    Root<ComunicazioneJpa> perRicevute(CriteriaQuery<?> query, Root<DestinatarioComunicazioneJpa> destinatario,
            UUID destinatarioId) {
        Root<ComunicazioneJpa> comunicazione = query.from(ComunicazioneJpa.class);
        List<Predicate> condizioni = comuni(query, comunicazione);
        var chiave = destinatario.get("id");
        condizioni.add(criteri.equal(chiave.get("comunicazioneId"), comunicazione.get("id")));
        condizioni.add(criteri.equal(chiave.get("destinatarioId"), destinatarioId));
        switch (filtro.ricezione()) {
            case CONFERMATA -> condizioni.add(criteri.isNotNull(destinatario.get("confermataIl")));
            case DA_CONFERMARE -> condizioni.add(criteri.isNull(destinatario.get("confermataIl")));
            case QUALSIASI -> { }
        }
        query.where(condizioni);
        return comunicazione;
    }

    private List<Predicate> comuni(CriteriaQuery<?> query, Root<ComunicazioneJpa> comunicazione) {
        List<Predicate> condizioni = new ArrayList<>();
        if (!filtro.testo().isEmpty()) {
            String modello = modelloRicerca(filtro.testo());
            condizioni.add(criteri.or(
                    criteri.like(criteri.lower(criteri.coalesce(comunicazione.get("titolo"), "")), modello, ESCAPE_LIKE),
                    criteri.like(criteri.lower(comunicazione.get("testo")), modello, ESCAPE_LIKE),
                    esisteAllegato(query, comunicazione, modello)));
        }
        if (filtro.destinatari() != null) {
            condizioni.add(criteri.equal(comunicazione.get("tipoDestinatari"), filtro.destinatari()));
        }
        if (filtro.genere() != FiltroGenere.QUALSIASI) {
            GenereComunicazione genere = filtro.genere() == FiltroGenere.PROMEMORIA
                    ? GenereComunicazione.PROMEMORIA : GenereComunicazione.COMUNICAZIONE;
            condizioni.add(criteri.equal(comunicazione.get("genere"), genere));
        }
        if (filtro.allegati() == FiltroAllegati.CON) {
            condizioni.add(esisteAllegato(query, comunicazione, null));
        } else if (filtro.allegati() == FiltroAllegati.SENZA) {
            condizioni.add(criteri.not(esisteAllegato(query, comunicazione, null)));
        }
        return condizioni;
    }

    /** Verifica la presenza di un allegato. Se il modello è presente, ne filtra anche il nome. */
    private Predicate esisteAllegato(CriteriaQuery<?> query, Root<ComunicazioneJpa> comunicazione, String modello) {
        var sottoquery = query.subquery(Integer.class);
        var allegato = sottoquery.from(AllegatoComunicazioneJpa.class);
        Predicate collegamento = criteri.equal(allegato.get("comunicazioneId"), comunicazione.get("id"));
        if (modello != null) {
            collegamento = criteri.and(collegamento,
                    criteri.like(criteri.lower(allegato.get("nomeFile")), modello, ESCAPE_LIKE));
        }
        return criteri.exists(sottoquery.select(criteri.literal(1)).where(collegamento));
    }

    /** Cerca una sottostringa ignorando le maiuscole e lasciando letterali i caratteri speciali di {@code like}. */
    private static String modelloRicerca(String testo) {
        String letterale = testo.toLowerCase(Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_");
        return "%" + letterale + "%";
    }
}
