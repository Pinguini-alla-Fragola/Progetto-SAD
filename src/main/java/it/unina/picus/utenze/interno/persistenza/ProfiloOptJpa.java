package it.unina.picus.utenze.interno.persistenza;

import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "utenze_profili_opt")
public class ProfiloOptJpa {
    @Id
    private UUID accountId;
    private String codiceStruttura;
    private String comuneCodice;
    private String codiceFiscale;
    private String sedeIndirizzo;
    private Double sedeLatitudine;
    private Double sedeLongitudine;
    private Long fotoVersione;

    protected ProfiloOptJpa() {
    }

    public ProfiloOptJpa(UUID accountId, String codiceStruttura, String comuneCodice, String codiceFiscale) {
        this.accountId = Objects.requireNonNull(accountId, "accountId obbligatorio");
        this.codiceStruttura = Objects.requireNonNull(codiceStruttura, "codiceStruttura obbligatorio");
        this.comuneCodice = Objects.requireNonNull(comuneCodice, "comuneCodice obbligatorio");
        this.codiceFiscale = Objects.requireNonNull(codiceFiscale, "codiceFiscale obbligatorio");
    }

    /**
     * Aggiorna il comune del profilo OPT. Se il comune cambia davvero, indirizzo e coordinate della sede non sono più
     * validi: si cancellano insieme e l'OPT deve indicare di nuovo la sede. La foto resta.
     *
     * @param nuovoComune codice del comune nel catalogo
     * @return {@code true} se una sede salvata è stata invalidata
     */
    public boolean aggiornaComune(String nuovoComune) {
        Objects.requireNonNull(nuovoComune, "comuneCodice obbligatorio");
        if (nuovoComune.equals(comuneCodice)) {
            return false;
        }
        this.comuneCodice = nuovoComune;
        boolean avevaSede = sedeIndirizzo != null || sedeLatitudine != null || sedeLongitudine != null;
        this.sedeIndirizzo = null;
        this.sedeLatitudine = null;
        this.sedeLongitudine = null;
        return avevaSede;
    }

    /**
     * Sostituisce la sede con l'indirizzo indicato e le sue coordinate.
     *
     * @param indirizzo via e numero civico già normalizzati
     * @param latitudine latitudine WGS84
     * @param longitudine longitudine WGS84
     */
    public void aggiornaSede(String indirizzo, double latitudine, double longitudine) {
        this.sedeIndirizzo = Objects.requireNonNull(indirizzo, "indirizzo obbligatorio");
        this.sedeLatitudine = latitudine;
        this.sedeLongitudine = longitudine;
    }

    /**
     * Registra una nuova versione della foto, sempre maggiore della precedente anche se l'orologio torna indietro.
     *
     * @param istante millisecondi correnti
     * @return versione assegnata
     */
    public long nuovaVersioneFoto(long istante) {
        fotoVersione = fotoVersione == null ? istante : Math.max(istante, fotoVersione + 1);
        return fotoVersione;
    }

    /** Toglie il riferimento alla foto. */
    public void rimuoviFoto() {
        fotoVersione = null;
    }

    public UUID getAccountId() { return accountId; }
    public String getCodiceStruttura() { return codiceStruttura; }
    public String getComuneCodice() { return comuneCodice; }
    public String getCodiceFiscale() { return codiceFiscale; }
    public String getSedeIndirizzo() { return sedeIndirizzo; }
    public Double getSedeLatitudine() { return sedeLatitudine; }
    public Double getSedeLongitudine() { return sedeLongitudine; }
    public Long getFotoVersione() { return fotoVersione; }
}
