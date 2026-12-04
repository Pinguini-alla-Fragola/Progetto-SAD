package it.unina.picus.catalogo.interno.dominio;

import java.util.List;
import java.util.Optional;

/**
 * Porta di persistenza del dominio per il ciclo di vita delle misure di catalogo.
 *
 * <p>Applica i principi GRASP <em>Protected Variations</em> e <em>Dependency Inversion</em>
 * isolando i casi d'uso applicativi dai dettagli JPA e SQL dell'adattatore di persistenza.</p>
 */
public interface MisuraRepository {

    /**
     * Restituisce tutte le misure censite, comprese quelle disattivate, ordinate per codice.
     *
     * @return elenco ordinato delle misure di catalogo
     */
    List<MisuraDiCatalogo> trovaTutte();

    /**
     * Carica la misura acquisendo un lock pessimistico in scrittura fino al termine della transazione.
     *
     * @param misuraId identificativo stabile della misura
     * @return misura trovata sotto lock, oppure vuoto se assente
     */
    Optional<MisuraDiCatalogo> cercaPerAggiornamento(long misuraId);

    /**
     * Rilegge la misura con un lock condiviso ({@code PESSIMISTIC_READ}) che dura fino al termine della
     * transazione del chiamante: chi la usa per una richiesta o un'offerta resta in contesa con la
     * disattivazione e la modifica della misura.
     *
     * @param misuraId identificativo stabile della misura
     * @return misura aggiornata sotto lock, oppure vuoto se assente
     */
    Optional<MisuraDiCatalogo> bloccaInLettura(long misuraId);

    /**
     * Persiste una nuova misura e restituisce l'istanza completa dell'identificativo generato,
     * oppure vuoto se il codice è già usato da un'altra misura, anche con maiuscole diverse.
     * L'unicità è garantita dall'indice del database, non da una lettura preventiva.
     *
     * @param misura nuova misura valida con {@code id == null}
     * @return misura persistita con identificativo assegnato, oppure vuoto in caso di codice duplicato
     */
    Optional<MisuraDiCatalogo> salvaNuova(MisuraDiCatalogo misura);

    /**
     * Persiste l'aggiornamento di una misura precedentemente caricata in scrittura,
     * oppure restituisce vuoto se il nuovo codice è già usato da un'altra misura.
     *
     * @param misura misura aggiornata con identificativo persistito
     * @return stato salvato della misura, oppure vuoto in caso di codice duplicato
     */
    Optional<MisuraDiCatalogo> aggiorna(MisuraDiCatalogo misura);
}
