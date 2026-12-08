package it.unina.picus.comunicazioni.interno.applicazione;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import it.unina.picus.comunicazioni.interno.dominio.BozzaComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.CampoComunicazione;
import it.unina.picus.shared.Errori;
import it.unina.picus.comunicazioni.interno.dominio.PlateaDestinatari;
import it.unina.picus.utenze.api.NomiAccountApi;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.api.UtenzeApi.AccountSintetico;

/**
 * Individua gli account che ricevono la comunicazione, chiedendo a Utenze quelli attivi. Gli account in attesa di
 * attivazione o revocati non ricevono comunicazioni.
 */
@Component
class DestinatariComunicazione {

    private final UtenzeApi utenze;
    private final NomiAccountApi nomiAccount;

    DestinatariComunicazione(UtenzeApi utenze, NomiAccountApi nomiAccount) {
        this.utenze = utenze;
        this.nomiAccount = nomiAccount;
    }

    /**
     * Restituisce gli account attivi della platea, in ordine di nome.
     *
     * @param platea ruoli degli account cercati
     * @return gli account attivi
     */
    List<AccountSintetico> attivi(PlateaDestinatari platea) {
        return platea.ruoli().stream().flatMap(ruolo -> utenze.elencoAccountAttivi(ruolo).stream())
                .sorted(Comparator.comparing(AccountSintetico::nomeVisualizzato, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(AccountSintetico::id))
                .toList();
    }

    /**
     * Restituisce gli account attivi della platea tra cui il Banco sceglie il gruppo, in ordine di nome, con il ruolo
     * e il comune che l'elenco usa per i filtri.
     *
     * @param platea ruoli degli account cercati
     * @return gli account selezionabili
     */
    List<AccountSelezionabile> selezionabili(PlateaDestinatari platea) {
        List<AccountSintetico> attivi = attivi(platea);
        Map<UUID, String> comuni = nomiAccount.comuni(attivi.stream().map(AccountSintetico::id)
                .collect(Collectors.toUnmodifiableSet()));
        return attivi.stream().map(account -> new AccountSelezionabile(account.id(), account.nomeVisualizzato(),
                account.ruolo(), comuni.get(account.id()))).toList();
    }

    /**
     * Restituisce i destinatari della bozza, già controllata dalle regole.
     *
     * @param bozza comunicazione con un tipo di destinatari valido
     * @param errori dove segnalare un gruppo con account non ammessi o un invio senza destinatari
     * @return gli account destinatari
     */
    Set<UUID> risolvi(BozzaComunicazione bozza, Errori errori) {
        PlateaDestinatari platea = PlateaDestinatari.di(bozza.tipo());
        Set<UUID> attivi = attivi(platea).stream().map(AccountSintetico::id).collect(Collectors.toUnmodifiableSet());
        if (!platea.gruppo()) {
            if (attivi.isEmpty()) {
                errori.aggiungi(CampoComunicazione.DESTINATARI_TIPO,
                        "Non ci sono account attivi a cui inviare la comunicazione");
            }
            return attivi;
        }
        if (!attivi.containsAll(bozza.gruppo())) {
            errori.aggiungi(CampoComunicazione.GRUPPO, gruppoNonAmmesso(platea.ruoli()));
        }
        return bozza.gruppo();
    }

    private static String gruppoNonAmmesso(Set<RuoloUtente> ruoli) {
        if (!ruoli.contains(RuoloUtente.OPERATORE)) {
            return "Il gruppo può contenere solo OPT attive";
        }
        return ruoli.contains(RuoloUtente.OPT) ? "Il gruppo può contenere solo OPT e operatori attivi"
                : "Il gruppo può contenere solo operatori attivi";
    }
}
