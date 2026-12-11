package it.unina.picus.stato.interno.applicazione;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;

import it.unina.picus.stato.interno.dominio.Incidente;
import it.unina.picus.stato.interno.dominio.Manutenzione;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Un archivio su file per ogni elenco pubblicato dal team, con un solo scrittore su tutti gli archivi. */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneArchivi {

    @Bean
    PercorsiArchivi percorsiArchivi(ProprietaStato stato, ProprietaGestione gestione) {
        return PercorsiArchivi.da(stato, gestione);
    }

    /**
     * Il blocco copre le cartelle di tutti i file scrivibili, anche quelle degli archivi del team fuori dalla cartella
     * dello storico. Si prende prima di leggere o scrivere qualunque archivio e si rilascia alla chiusura.
     */
    @Bean(destroyMethod = "close")
    BloccoArchivi bloccoArchivi(PercorsiArchivi percorsi) {
        return BloccoArchivi.prendi(percorsi);
    }

    @Bean
    @DependsOn("bloccoArchivi")
    ArchivioElenco<Incidente> archivioIncidenti(PercorsiArchivi percorsi, JsonMapper json) {
        return new ArchivioElencoSuFile<>("degli incidenti", percorsi.incidenti(), new TypeReference<>() {}, json);
    }

    @Bean
    @DependsOn("bloccoArchivi")
    ArchivioElenco<Manutenzione> archivioManutenzioni(PercorsiArchivi percorsi, JsonMapper json) {
        return new ArchivioElencoSuFile<>("delle manutenzioni", percorsi.manutenzioni(), new TypeReference<>() {}, json);
    }
}
