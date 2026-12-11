package it.unina.picus.comunicazioni.interno.integrazioni;

import it.unina.picus.comunicazioni.interno.dominio.AvvisoDispositivo;
import it.unina.picus.comunicazioni.interno.dominio.PostinoNotifiche;

/** Senza la chiave di Firebase nessun avviso parte: le notifiche restano nella campanella. */
final class PostinoSpento implements PostinoNotifiche {

    @Override
    public EsitoInvio invia(String token, AvvisoDispositivo avviso) {
        return EsitoInvio.SIMULATO;
    }
}
