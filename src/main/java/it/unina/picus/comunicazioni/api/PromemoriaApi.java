package it.unina.picus.comunicazioni.api;

import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Promemoria trimestrali e anteprima dei destinatari risolti dal sistema. */
public interface PromemoriaApi {
    PromemoriaInviato invia(IdentitaAutenticata attore, DatiPromemoria dati);
    List<Destinatario> destinatari(IdentitaAutenticata attore, DatiRichiesti datiRichiesti, Integer anno,
                                   Integer trimestre, Selezione destinatariTipo, List<UUID> gruppo);

    enum TipoComunicazione { LIBERA, PROMEMORIA_SCHEDE, PROMEMORIA_CONTEGGI }
    enum DatiRichiesti { SCHEDE, CONTEGGI }
    enum Selezione {
        TUTTI_GLI_OPERATORI, SENZA_SCHEDA, GRUPPO_OPERATORI,
        TUTTE_LE_OPT, SENZA_CONTEGGI, GRUPPO_OPT
    }

    record DatiPromemoria(DatiRichiesti datiRichiesti, Integer anno, Integer trimestre, LocalDate scadenza,
                          Selezione destinatariTipo, List<UUID> gruppo) {}

    record Destinatario(UUID id, String nome) {}
    record Periodo(int anno, int trimestre) {}

    record PromemoriaInviato(UUID id, String titolo, Instant inviataIl, Selezione destinatariTipo,
                             int destinatari, TipoComunicazione tipo, Periodo periodo, LocalDate scadenza) {}
}
