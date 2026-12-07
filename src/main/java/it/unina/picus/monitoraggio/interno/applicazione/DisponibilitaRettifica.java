package it.unina.picus.monitoraggio.interno.applicazione;

import java.time.Instant;

import it.unina.picus.monitoraggio.interno.dominio.FinestraCorrezioni;
import it.unina.picus.monitoraggio.interno.dominio.FinestraCorrezioni.Stato;

/**
 * Stato della finestra di rettifica come lo vede chi ha inviato i dati: se può correggerli e fino a quando. Non
 * espone la revisione né le altre impostazioni del Banco.
 *
 * @param stato aperta, chiusa o scaduta nell'istante della lettura
 * @param scadenza ultimo istante ammesso se le rettifiche sono abilitate; {@code null} se non c'è o se sono chiuse
 */
public record DisponibilitaRettifica(Stato stato, Instant scadenza) {

    static DisponibilitaRettifica di(FinestraCorrezioni finestra, Instant adesso) {
        return new DisponibilitaRettifica(finestra.stato(adesso), finestra.abilitate() ? finestra.scadenza() : null);
    }

    /** {@return se la finestra ammette ora una rettifica} */
    public boolean aperta() {
        return stato == Stato.APERTA;
    }
}
