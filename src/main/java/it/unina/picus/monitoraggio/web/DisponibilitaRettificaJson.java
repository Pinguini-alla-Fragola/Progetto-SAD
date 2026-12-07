package it.unina.picus.monitoraggio.web;

import java.time.Instant;

import it.unina.picus.monitoraggio.interno.applicazione.DisponibilitaRettifica;

/**
 * Finestra di rettifica come la vede chi ha inviato i dati.
 *
 * @param stato {@code APERTA}, {@code CHIUSA} o {@code SCADUTA} nell'istante della lettura
 * @param scadenza ultimo istante ammesso; {@code null} se non c'è o se le rettifiche sono chiuse
 * @param aperta se ora la rettifica è ammessa
 */
record DisponibilitaRettificaJson(String stato, Instant scadenza, boolean aperta) {

    static DisponibilitaRettificaJson da(DisponibilitaRettifica disponibilita) {
        return new DisponibilitaRettificaJson(disponibilita.stato().name(), disponibilita.scadenza(),
                disponibilita.aperta());
    }
}
