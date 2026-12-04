package it.unina.picus.catalogo.interno.applicazione;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.catalogo.api.SelezioneMisureApi;
import it.unina.picus.catalogo.interno.dominio.MisuraDiCatalogo;
import it.unina.picus.catalogo.interno.dominio.MisuraRepository;

/**
 * Implementazione applicativa della verifica transazionale di selezionabilità delle misure
 * tramite lock condiviso ({@code PESSIMISTIC_READ}) in contesa con la disattivazione.
 */
@Component
class ServizioSelezioneMisure implements SelezioneMisureApi {

    private final MisuraRepository misure;

    ServizioSelezioneMisure(MisuraRepository misure) {
        this.misure = misure;
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean bloccaMisuraAttiva(long misuraId) {
        return misure.bloccaInLettura(misuraId).filter(MisuraDiCatalogo::attiva).isPresent();
    }
}
