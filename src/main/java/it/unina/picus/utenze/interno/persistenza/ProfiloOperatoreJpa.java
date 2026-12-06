package it.unina.picus.utenze.interno.persistenza;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "utenze_profili_operatore")
public class ProfiloOperatoreJpa {
    @Id
    private UUID accountId;
    private String tipologia;
    private String comuneCodice;
    private boolean centroPicus;
    private String telefono;
    private String codiceFiscale;
    private LocalDate dataNascita;
    private String luogoNascitaCodice;

    protected ProfiloOperatoreJpa() {
    }

    public ProfiloOperatoreJpa(UUID accountId, String tipologia, String comuneCodice, boolean centroPicus,
            String telefono, String codiceFiscale, LocalDate dataNascita, String luogoNascitaCodice) {
        this.accountId = accountId;
        this.tipologia = tipologia;
        this.comuneCodice = comuneCodice;
        this.centroPicus = centroPicus;
        this.telefono = telefono;
        this.codiceFiscale = codiceFiscale;
        this.dataNascita = dataNascita;
        this.luogoNascitaCodice = luogoNascitaCodice;
    }

    public UUID getAccountId() { return accountId; }
    public String getTipologia() { return tipologia; }
    public String getComuneCodice() { return comuneCodice; }
    public boolean isCentroPicus() { return centroPicus; }
    public String getTelefono() { return telefono; }
    public String getCodiceFiscale() { return codiceFiscale; }
    public LocalDate getDataNascita() { return dataNascita; }
    public String getLuogoNascitaCodice() { return luogoNascitaCodice; }

    public void registraNascita(LocalDate dataNascita, String luogoNascitaCodice) {
        this.dataNascita = dataNascita;
        this.luogoNascitaCodice = luogoNascitaCodice;
    }
}
