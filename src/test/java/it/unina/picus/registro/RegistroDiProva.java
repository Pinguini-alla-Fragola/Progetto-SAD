package it.unina.picus.registro;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Supporto dei test della #376 che leggono il registro delle operazioni da PostgreSQL.
 *
 * <p>Ogni comando tracciato di qualunque test scrive una voce, quindi chi conta o elenca le voci svuota il registro
 * prima di ogni caso. Pulire anche dopo non serve: le altre classi non leggono il registro.</p>
 */
public final class RegistroDiProva {

    private RegistroDiProva() {
    }

    /**
     * Toglie tutte le voci del registro. Il trigger della migrazione V55 vieta di modificarle, non di eliminarle.
     *
     * @param jdbc accesso al database del contesto di prova
     */
    public static void svuota(JdbcTemplate jdbc) {
        jdbc.update("delete from registro_operazioni");
    }
}
