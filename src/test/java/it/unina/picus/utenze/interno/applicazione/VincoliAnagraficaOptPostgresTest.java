package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * I conflitti dell'anagrafica OPT si riconoscono dal nome esatto del vincolo: i nomi devono esistere nello schema
 * creato dalle migrazioni, altrimenti un conflitto concorrente diventerebbe un errore tecnico.
 */
@IntegrazionePostgresql
@DisplayName("Nomi dei vincoli dell'anagrafica OPT nello schema")
class VincoliAnagraficaOptPostgresTest {

    @Autowired
    private JdbcTemplate jdbc;

    @ParameterizedTest
    @ValueSource(strings = {
            ConflittiAnagraficaOpt.VINCOLO_EMAIL,
            ConflittiAnagraficaOpt.VINCOLO_CODICE_STRUTTURA,
            ConflittiAnagraficaOpt.VINCOLO_COMUNE})
    @DisplayName("Ogni vincolo riconosciuto esiste come vincolo o indice unico")
    void vincoloPresente(String nome) {
        Boolean presente = jdbc.queryForObject("""
                select exists(select 1 from pg_constraint where conname = ?)
                    or exists(select 1 from pg_indexes where indexname = ?)
                """, Boolean.class, nome, nome);

        assertThat(presente).as(nome).isTrue();
    }
}
