package it.unina.picus.catalogo.interno.applicazione;

import it.unina.picus.catalogo.api.CatalogoApi;
import it.unina.picus.catalogo.api.CatalogoApi.DatiMisura;
import it.unina.picus.catalogo.api.CatalogoApi.Misura;
import it.unina.picus.catalogo.interno.dominio.CodiceMisura;
import it.unina.picus.catalogo.interno.dominio.CodiceMisuraDuplicatoException;
import it.unina.picus.catalogo.interno.dominio.MisuraDiCatalogo;
import it.unina.picus.catalogo.interno.dominio.MisuraNonTrovataException;
import it.unina.picus.catalogo.interno.dominio.MisuraRepository;
import it.unina.picus.catalogo.interno.dominio.RegoleAccessoCatalogo;
import it.unina.picus.catalogo.interno.dominio.StatoMisuraCambiatoException;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Gestisce l'elenco amministrativo, la creazione, la modifica e la disattivazione delle misure (#163).
 * Usa i DTO definiti da {@link CatalogoApi} per i dati e lo stato delle misure.
 *
 * <p>Applica il pattern <em>Service Layer</em> (GRASP <em>Controller</em> / GoF <em>Facade</em>):
 * delimita le transazioni, verifica il ruolo del Banco tramite {@link RegoleAccessoCatalogo}
 * e orchestra il dominio {@link MisuraDiCatalogo} attraverso {@link MisuraRepository}.</p>
 */
@Service
@Transactional(readOnly = true)
public class ServizioGestioneCatalogo {

    /** Codici provati per una misura senza codice prima di arrendersi alle creazioni concorrenti. */
    static final int TENTATIVI_CODICE = 10;

    private final MisuraRepository misure;
    private final SegnaliCatalogo segnali;

    /**
     * Costruisce il servizio con la porta repository delle misure.
     *
     * @param misure repository delle misure del catalogo
     * @param segnali segnali per chi legge le misure
     */
    ServizioGestioneCatalogo(MisuraRepository misure, SegnaliCatalogo segnali) {
        this.misure = misure;
        this.segnali = segnali;
    }

    /**
     * Elenca per il Banco tutte le misure del catalogo, comprese quelle disattivate.
     *
     * @param attore identità verificata del Banco di coordinamento
     * @return misure presenti in catalogo con il rispettivo stato di attivazione
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è il Banco
     */
    public List<Misura> elencoMisure(IdentitaAutenticata attore) {
        RegoleAccessoCatalogo.verificaBanco(attore);
        return misure.trovaTutte().stream().map(MisuraDiCatalogo::aDto).toList();
    }

    /**
     * Crea una nuova misura attiva dopo aver verificato permessi, validità e unicità del codice. Senza codice le
     * assegna il successivo della serie: se una creazione concorrente lo ha appena preso, passa a quello dopo.
     *
     * @param attore identità verificata del Banco di coordinamento
     * @param dati dati descrittivi e di modalità della nuova misura; codice {@code null} per farlo assegnare
     * @return misura registrata completa dell'identificativo stabile
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è il Banco
     * @throws it.unina.picus.catalogo.interno.dominio.DatiMisuraNonValidiException se i dati sono incompleti o invalidi
     * @throws CodiceMisuraDuplicatoException se il codice è già utilizzato nel catalogo
     */
    @Transactional
    public Misura creaMisura(IdentitaAutenticata attore, DatiMisura dati) {
        RegoleAccessoCatalogo.verificaBanco(attore);
        Optional<MisuraDiCatalogo> salvata = dati.codice() == null ? salvaConCodiceAssegnato(dati)
                : misure.salvaNuova(MisuraDiCatalogo.nuova(dati));
        Misura creata = salvata.orElseThrow(CodiceMisuraDuplicatoException::new).aDto();
        segnali.misure();
        return creata;
    }

    private Optional<MisuraDiCatalogo> salvaConCodiceAssegnato(DatiMisura dati) {
        Optional<MisuraDiCatalogo> salvata = Optional.empty();
        for (int tentativo = 0; salvata.isEmpty() && tentativo < TENTATIVI_CODICE; tentativo++) {
            // Un codice preso nel frattempo è già confermato: la nuova lettura lo vede e la serie avanza.
            String codice = CodiceMisura.successivo(misure.trovaTutte().stream().map(MisuraDiCatalogo::codice).toList());
            salvata = misure.salvaNuova(MisuraDiCatalogo.nuova(
                    new DatiMisura(codice, dati.nome(), dati.descrizione(), dati.erogabileADistanza())));
        }
        return salvata;
    }

    /**
     * Aggiorna i dati o lo stato di attivazione di una misura mantenendone l'identificativo storico.
     *
     * @param attore identità verificata del Banco di coordinamento
     * @param misuraId identificativo della misura esistente
     * @param dati nuovi dati della misura
     * @param attiva nuovo stato di attivazione
     * @return misura aggiornata con il medesimo identificativo
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è il Banco
     * @throws MisuraNonTrovataException se la misura è inesistente
     * @throws it.unina.picus.catalogo.interno.dominio.DatiMisuraNonValidiException se i dati sono invalidi
     * @throws CodiceMisuraDuplicatoException se il codice entra in conflitto con un'altra misura
     */
    @Transactional
    public Misura aggiornaMisura(IdentitaAutenticata attore, long misuraId, DatiMisura dati, boolean attiva) {
        return aggiorna(misuraInScrittura(attore, misuraId), dati, attiva);
    }

    /**
     * Come {@link #aggiornaMisura(IdentitaAutenticata, long, DatiMisura, boolean)}, ma senza riportare indietro uno
     * stato di attivazione che un'altra sessione ha cambiato dopo la lettura del client (#487): il confronto avviene
     * sotto il lock della misura.
     *
     * @param attore identità verificata del Banco di coordinamento
     * @param misuraId identificativo della misura esistente
     * @param dati nuovi dati della misura
     * @param attiva nuovo stato di attivazione
     * @param attivaLetta stato di attivazione che il client aveva letto; {@code null} se non lo indica
     * @return misura aggiornata con il medesimo identificativo
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è il Banco
     * @throws MisuraNonTrovataException se la misura è inesistente
     * @throws it.unina.picus.catalogo.interno.dominio.DatiMisuraNonValidiException se i dati sono invalidi
     * @throws CodiceMisuraDuplicatoException se il codice entra in conflitto con un'altra misura
     * @throws StatoMisuraCambiatoException se lo stato salvato non è più quello letto e la modifica lo cambierebbe
     */
    @Transactional
    public Misura aggiornaMisura(IdentitaAutenticata attore, long misuraId, DatiMisura dati, boolean attiva,
            Boolean attivaLetta) {
        MisuraDiCatalogo esistente = misuraInScrittura(attore, misuraId);
        boolean attivaOra = esistente.attiva();
        if (attivaLetta != null && attivaLetta.booleanValue() != attivaOra && attiva != attivaOra) {
            throw new StatoMisuraCambiatoException(attivaOra);
        }
        return aggiorna(esistente, dati, attiva);
    }

    private Misura aggiorna(MisuraDiCatalogo esistente, DatiMisura dati, boolean attiva) {
        Misura aggiornata = misure.aggiorna(esistente.aggiorna(dati, attiva))
                .orElseThrow(CodiceMisuraDuplicatoException::new)
                .aDto();
        segnali.misure();
        return aggiornata;
    }

    /**
     * Disattiva una misura mantenendo dati e identificativo nello storico.
     *
     * <p>L'operazione è idempotente: se la misura risulta già disattivata restituisce lo stato
     * corrente senza applicare nuove scritture.</p>
     *
     * @param attore identità verificata del Banco di coordinamento
     * @param misuraId identificativo della misura da disattivare
     * @return misura nello stato disattivato
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è il Banco
     * @throws MisuraNonTrovataException se la misura è inesistente
     * @throws IllegalStateException se il salvataggio segnala un conflitto di unicità inatteso
     */
    @Transactional
    public Misura disattivaMisura(IdentitaAutenticata attore, long misuraId) {
        MisuraDiCatalogo esistente = misuraInScrittura(attore, misuraId);
        if (!esistente.attiva()) {
            return esistente.aDto();
        }
        Misura disattivata = misure.aggiorna(esistente.disattiva())
                .orElseThrow(() -> new IllegalStateException(
                        "Conflitto di unicità inatteso durante la disattivazione della misura"))
                .aDto();
        segnali.misure();
        return disattivata;
    }

    private MisuraDiCatalogo misuraInScrittura(IdentitaAutenticata attore, long misuraId) {
        RegoleAccessoCatalogo.verificaBanco(attore);
        return misure.cercaPerAggiornamento(misuraId).orElseThrow(MisuraNonTrovataException::new);
    }
}
