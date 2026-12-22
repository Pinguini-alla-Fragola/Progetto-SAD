package it.unina.picus.utenze.interno.persistenza;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Repository;

import it.unina.picus.utenze.interno.dominio.ArchivioFotoOpt;
import it.unina.picus.utenze.interno.dominio.FinestraRipristino;
import it.unina.picus.utenze.interno.dominio.FotoOpt;

/** Foto delle OPT in {@code utenze_foto_opt}, con la versione del profilo e la data di revoca dell'account. */
@Repository
class ArchivioFotoOptJpa implements ArchivioFotoOpt {

    private final AccountRepository accounts;
    private final ProfiloOptRepository profili;
    private final FotoOptRepository foto;
    private final FinestraRipristino finestra;

    ArchivioFotoOptJpa(AccountRepository accounts, ProfiloOptRepository profili, FotoOptRepository foto,
            FinestraRipristino finestra) {
        this.accounts = accounts;
        this.profili = profili;
        this.foto = foto;
        this.finestra = finestra;
    }

    @Override
    public Optional<FotoOpt> conservata(UUID optId, Instant ora) {
        return accounts.findById(optId)
                .filter(account -> finestra.datiConservati(account.getRevocatoIl(), ora))
                .flatMap(account -> profili.findById(optId))
                .filter(profilo -> profilo.getFotoVersione() != null)
                .flatMap(profilo -> foto.findById(optId).map(f ->
                        new FotoOpt(f.getTipoMime(), f.getContenuto(), profilo.getFotoVersione())));
    }
}
