package it.unina.picus.rendicontazione.comune;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import it.unina.picus.rendicontazione.dominio.FigureDiProva;

/**
 * Account sintetici dei test: la replica dei compilatori come la scriverebbero gli eventi di Utenze, le anagrafiche
 * e gli operatori attivi esposti da Utenze simulata, e il token dell'utente che PICUS firmerebbe per ognuno.
 */
public final class CompilatoriDiProva {

    private final JdbcTemplate jdbc;
    private final Map<UUID, Ruolo> ruoli = new LinkedHashMap<>();

    /**
     * @param jdbc accesso al database del contesto
     */
    public CompilatoriDiProva(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** {@return un account del Banco: non è un compilatore e non entra nella replica} */
    public UUID banco() {
        UUID id = UUID.randomUUID();
        ruoli.put(id, Ruolo.BANCO);
        return id;
    }

    /**
     * Operatore attivo con il profilo indicato.
     *
     * @param nome nome nel profilo
     * @param cognome cognome nel profilo
     * @param tipologia tipologia dell'operatore, il riferimento mostrato al Banco
     * @param codiceFiscale codice fiscale, anche {@code null}
     * @return l'account
     */
    public UUID operatore(String nome, String cognome, String tipologia, String codiceFiscale) {
        UUID id = UUID.randomUUID();
        ruoli.put(id, Ruolo.OPERATORE);
        replica(id, "OPERATORE", "ATTIVO", nome + " " + cognome, tipologia, 1);
        UtenzeDiProva.anagrafica(id, nome, cognome, codiceFiscale);
        attivi();
        return id;
    }

    /**
     * OPT attiva.
     *
     * @param nome nome visualizzato
     * @param codiceStruttura codice della struttura, il riferimento mostrato al Banco
     * @return l'account
     */
    public UUID opt(String nome, String codiceStruttura) {
        UUID id = UUID.randomUUID();
        ruoli.put(id, Ruolo.OPT);
        replica(id, "OPT", "ATTIVO", nome, codiceStruttura, 1);
        attivi();
        return id;
    }

    /**
     * Cambia lo stato di un compilatore nella replica e negli attivi di Utenze.
     *
     * @param id account
     * @param stato nuovo stato
     */
    public void stato(UUID id, String stato) {
        jdbc.update("update compilatori set stato = ?, sequenza = sequenza + 1 where account_id = ?", stato, id);
        attivi();
    }

    /**
     * @param id account
     * @return la richiesta con il token dell'utente firmato come lo firma PICUS, in {@code Authorization: Bearer}
     */
    public RequestPostProcessor token(UUID id) {
        return UtenzeDiProva.bearer(id, ruoli.get(id).name());
    }

    /**
     * Svuota schede, completezze, eventi e replica, chiude le rettifiche e riporta le figure professionali alle tre
     * della migrazione; la fotografia resta caricata.
     */
    public void svuota() {
        jdbc.update("delete from schede");
        jdbc.update("delete from figure where id not in (?, ?, ?)", FigureDiProva.ASSISTENTE_SOCIALE,
                FigureDiProva.PSICOLOGO, FigureDiProva.MEDIATORE);
        // Anche le tre del modello si eliminano: chi l'ha tolta in un test la ritrova nel successivo.
        jdbc.update("""
                insert into figure (id, nome, posizione, attiva)
                values (?, 'Assistente sociale', 1, true), (?, 'Psicologo', 2, true),
                    (?, 'Mediatore socio culturale', 3, true)
                on conflict (id) do update set nome = excluded.nome, posizione = excluded.posizione, attiva = true
                """, FigureDiProva.ASSISTENTE_SOCIALE, FigureDiProva.PSICOLOGO, FigureDiProva.MEDIATORE);
        jdbc.update("update elenco_figure set versione_record = 0");
        jdbc.update("delete from completezza_trimestri");
        jdbc.update("delete from outbox");
        jdbc.update("delete from messaggi_ricevuti");
        jdbc.update("delete from compilatori");
        jdbc.update("update finestre_rettifica set correzioni_abilitate = false, scadenza_correzioni = null");
        ruoli.clear();
        UtenzeDiProva.ripristina();
    }

    private void replica(UUID id, String ruolo, String stato, String nome, String riferimento, long sequenza) {
        jdbc.update("""
                insert into compilatori (account_id, ruolo, stato, nome, riferimento, sequenza, aggiornato_il)
                values (?, ?, ?, ?, ?, ?, ?)
                """, id, ruolo, stato, nome, riferimento, sequenza, Timestamp.from(Instant.now()));
    }

    private void attivi() {
        for (String ruolo : List.of("OPERATORE", "OPT")) {
            UtenzeDiProva.attivi(ruolo, jdbc.queryForList(
                    "select account_id from compilatori where ruolo = ? and stato = 'ATTIVO'", UUID.class, ruolo));
        }
    }
}
