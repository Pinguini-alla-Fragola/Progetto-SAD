package it.unina.picus.registro.interno.applicazione;

import java.time.Instant;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import it.unina.picus.registro.api.AnnotazioniApi;
import it.unina.picus.registro.interno.dominio.EsitoOperazione;
import it.unina.picus.registro.interno.dominio.VoceRegistro;
import it.unina.picus.utenze.api.RuoloUtente;

/** Scrive le voci annotate direttamente dagli altri moduli, con le stesse regole di forma delle voci del filtro. */
@Service
class AnnotazioniDirette implements AnnotazioniApi {

    private static final Logger LOG = LoggerFactory.getLogger(AnnotazioniDirette.class);

    private final RegistroOperazioni registro;

    AnnotazioniDirette(RegistroOperazioni registro) {
        this.registro = registro;
    }

    @Override
    public void annota(Instant istante, String operazione, int stato, UUID accountId, RuoloUtente ruolo,
            String indirizzoIp, String risorsa) {
        try {
            registro.registra(new VoceRegistro(istante, operazione, EsitoOperazione.daStato(stato), accountId, ruolo,
                    indirizzoIp, risorsa));
        } catch (RuntimeException e) {
            LOG.error("Voce del registro delle operazioni non scritta per {}", operazione, e);
        }
    }
}
