package it.unina.picus.stato.interno.applicazione;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import it.unina.picus.stato.interno.dominio.Incidente;
import it.unina.picus.stato.interno.dominio.Manutenzione;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Un archivio su file per ogni elenco pubblicato dal team. */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneArchivi {

    @Bean
    PercorsiArchivi percorsiArchivi(ProprietaStato stato, ProprietaGestione gestione) {
        return PercorsiArchivi.da(stato, gestione);
    }

    @Bean
    ArchivioElenco<Incidente> archivioIncidenti(PercorsiArchivi percorsi, JsonMapper json) {
        return new ArchivioElencoSuFile<>("degli incidenti", percorsi.incidenti(), new TypeReference<>() {}, json);
    }

    @Bean
    ArchivioElenco<Manutenzione> archivioManutenzioni(PercorsiArchivi percorsi, JsonMapper json) {
        return new ArchivioElencoSuFile<>("delle manutenzioni", percorsi.manutenzioni(), new TypeReference<>() {}, json);
    }
}
