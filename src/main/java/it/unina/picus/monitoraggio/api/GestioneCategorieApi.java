package it.unina.picus.monitoraggio.api;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Gestione Banco delle versioni di categorie per tracciato. */
public interface GestioneCategorieApi {
    List<Versione> elenco(IdentitaAutenticata attore, String tracciato);
    Versione crea(IdentitaAutenticata attore, String tracciato, Bozza bozza);
    Versione aggiorna(IdentitaAutenticata attore, String tracciato, UUID id, Bozza bozza);
    Pubblicazione pubblica(IdentitaAutenticata attore, String tracciato, UUID id, Integer anno, Integer trimestre);

    record Voce(String nome, String descrizione, String codice) {}
    record Bozza(String etichetta, List<Voce> voci, Long versioneRecord) {}
    record Versione(UUID id, String etichetta, String codiceVersione, String stato, long versioneRecord,
                    List<Trimestre> trimestriAssegnati, List<Voce> voci) {}
    record Pubblicazione(String tracciato, int anno, int trimestre, UUID versioneId, Instant pubblicataIl) {}
}
