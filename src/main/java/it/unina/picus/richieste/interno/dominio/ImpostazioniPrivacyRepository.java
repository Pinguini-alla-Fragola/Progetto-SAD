package it.unina.picus.richieste.interno.dominio;

import java.time.Instant;
import java.util.UUID;

/** Porta di persistenza dell'impostazione del Banco sulla privacy delle descrizioni (#257). */
public interface ImpostazioniPrivacyRepository {

    /** {@return impostazione corrente} */
    ImpostazioniPrivacy leggi();

    /**
     * Rilegge l'impostazione sotto lock condiviso fino al termine della transazione: una modifica concorrente aspetta
     * il commit di chi registra, e una già confermata si vede.
     *
     * @return impostazione corrente
     */
    ImpostazioniPrivacy bloccaPerRegistrazione();

    /**
     * Modifica l'impostazione solo se è ancora alla revisione letta dal Banco.
     *
     * @param oscuramentoAttivo nuovo valore
     * @param versioneLetta revisione da cui parte la modifica
     * @param autoreId account del Banco che la modifica
     * @param istante istante della modifica
     * @return {@code false} se nel frattempo un altro utente ha cambiato l'impostazione
     */
    boolean aggiorna(boolean oscuramentoAttivo, long versioneLetta, UUID autoreId, Instant istante);
}
