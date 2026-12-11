package it.unina.picus.utenze.interno.persistenza;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import it.unina.picus.utenze.interno.applicazione.DispositivoConnesso;

/** Riga di un dispositivo connesso (#532): vedi {@link DispositivoConnesso}. */
@Entity
@Table(name = "utenze_accessi_persistenti")
class AccessoPersistenteJpa {

    @Id
    private UUID id;
    private UUID accountId;
    private String impronta;
    private String improntaPrecedente;
    private Instant ruotatoIl;
    private long versioneCredenziali;
    private Instant creatoIl;
    private Instant usatoIl;
    private Instant scadenza;

    protected AccessoPersistenteJpa() {
    }

    AccessoPersistenteJpa(DispositivoConnesso dispositivo) {
        this.id = dispositivo.id();
        this.accountId = dispositivo.accountId();
        this.creatoIl = dispositivo.creatoIl();
        aggiorna(dispositivo);
    }

    /** Copia i dati che cambiano: segreto, rotazione, versione, ultimo uso e scadenza. */
    final void aggiorna(DispositivoConnesso dispositivo) {
        this.impronta = dispositivo.impronta();
        this.improntaPrecedente = dispositivo.improntaPrecedente();
        this.ruotatoIl = dispositivo.ruotatoIl();
        this.versioneCredenziali = dispositivo.versioneCredenziali();
        this.usatoIl = dispositivo.usatoIl();
        this.scadenza = dispositivo.scadenza();
    }

    DispositivoConnesso dispositivo() {
        return new DispositivoConnesso(id, accountId, impronta, improntaPrecedente, ruotatoIl, versioneCredenziali,
                creatoIl, usatoIl, scadenza);
    }
}
