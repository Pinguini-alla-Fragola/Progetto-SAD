package it.unina.picus.utenze.interno.persistenza;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Repository;

import it.unina.picus.utenze.interno.applicazione.ArchivioDispositivi;
import it.unina.picus.utenze.interno.applicazione.DispositivoConnesso;

/** Dispositivi connessi su PostgreSQL, tabella {@code utenze_accessi_persistenti} (V80). */
@Repository
class ArchivioDispositiviJpa implements ArchivioDispositivi {

    private final AccessoPersistenteRepository righe;

    ArchivioDispositiviJpa(AccessoPersistenteRepository righe) {
        this.righe = righe;
    }

    @Override
    public void registra(DispositivoConnesso dispositivo) {
        righe.save(new AccessoPersistenteJpa(dispositivo));
    }

    @Override
    public Optional<DispositivoConnesso> bloccaPerAggiornare(UUID id) {
        return righe.findByIdForUpdate(id).map(AccessoPersistenteJpa::dispositivo);
    }

    @Override
    public void aggiorna(DispositivoConnesso dispositivo) {
        righe.findById(dispositivo.id()).ifPresent(riga -> riga.aggiorna(dispositivo));
    }

    @Override
    public void dimentica(DispositivoConnesso dispositivo) {
        righe.rimuoviDellAccount(dispositivo.id(), dispositivo.accountId());
    }

    @Override
    public void dimentica(UUID id) {
        righe.rimuovi(id);
    }

    @Override
    public boolean esiste(UUID id, UUID accountId) {
        return righe.existsByIdAndAccountId(id, accountId);
    }

    @Override
    public void dimenticaTuttiDellAccount(UUID accountId) {
        righe.rimuoviTuttiDellAccount(accountId);
    }

    @Override
    public void dimenticaNonPiuValidi(UUID accountId, long versioneCredenziali, Instant ora) {
        righe.rimuoviNonPiuValidi(accountId, versioneCredenziali, ora);
    }

    @Override
    public int dimenticaScaduti(Instant ora) {
        return righe.rimuoviScaduti(ora);
    }
}
