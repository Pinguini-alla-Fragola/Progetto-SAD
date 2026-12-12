package it.unina.picus.utenze.interno.integrazioni;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import it.unina.picus.utenze.interno.applicazione.AvvisoSicurezza;
import it.unina.picus.utenze.interno.applicazione.InvioEmail;

/** Senza SMTP registra nel log che un link è stato generato, senza indirizzo né token. */
class InvioEmailSimulato implements InvioEmail {

    private static final Logger LOG = LoggerFactory.getLogger(InvioEmailSimulato.class);

    @Override
    public boolean isSimulato() {
        return true;
    }

    @Override
    public void inviaLinkAttivazione(String emailDestinatario, String nomeDestinatario, String tokenInChiaro) {
        LOG.info("Link di attivazione generato in modalità simulata (trasporto=LOG)");
    }

    @Override
    public void inviaLinkResetPassword(String emailDestinatario, String nomeDestinatario, String tokenInChiaro) {
        LOG.info("Link di reset generato in modalità simulata (trasporto=LOG)");
    }

    @Override
    public void inviaAvvisoSicurezza(String emailDestinatario, AvvisoSicurezza avviso) {
        LOG.info("Avviso di sicurezza in modalità simulata (trasporto=LOG, avviso={})", avviso);
    }
}
