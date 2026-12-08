package it.unina.picus.utenze.interno.persistenza;

import java.util.UUID;

import it.unina.picus.utenze.interno.dominio.NomeOperatore;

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
    private String nome;
    private String cognome;

    protected ProfiloOperatoreJpa() {
    }

    public ProfiloOperatoreJpa(UUID accountId, NomeOperatore nome, String tipologia, String comuneCodice,
            boolean centroPicus, String telefono, String codiceFiscale) {
        this.accountId = accountId;
        this.nome = nome.nome();
        this.cognome = nome.cognome();
        this.tipologia = tipologia;
        this.comuneCodice = comuneCodice;
        this.centroPicus = centroPicus;
        this.telefono = telefono;
        this.codiceFiscale = codiceFiscale;
    }

    /**
     * Sostituisce nome e cognome, corretti dall'operatore nel proprio profilo.
     *
     * @param nuovo nome e cognome già validati
     */
    public void rinomina(NomeOperatore nuovo) {
        this.nome = nuovo.nome();
        this.cognome = nuovo.cognome();
    }

    /**
     * @param nomeAccount nome visualizzato dell'account, per gli operatori creati prima dei campi separati
     * @return nome e cognome salvati, oppure il nome dell'account diviso al primo spazio
     */
    public NomeOperatore nome(String nomeAccount) {
        return nome == null ? NomeOperatore.dividi(nomeAccount) : new NomeOperatore(nome, cognome);
    }

    public UUID getAccountId() { return accountId; }
    public String getTipologia() { return tipologia; }
    public String getComuneCodice() { return comuneCodice; }
    public boolean isCentroPicus() { return centroPicus; }
    public String getTelefono() { return telefono; }
    public String getCodiceFiscale() { return codiceFiscale; }
}
