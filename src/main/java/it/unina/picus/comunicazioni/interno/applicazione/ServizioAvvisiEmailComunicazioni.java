package it.unina.picus.comunicazioni.interno.applicazione;

import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail;
import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail.AvvisoDestinatario;
import it.unina.picus.comunicazioni.interno.dominio.RegoleAccessoComunicazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.NomiAccountApi;

/**
 * Mostra al Banco gli avvisi email di una comunicazione e rimette in coda quelli non riusciti. Il permesso si controlla
 * prima di cercare la comunicazione, come per i riscontri: chi non è il Banco riceve sempre lo stesso diniego.
 */
@Service
@Profile("!skeleton")
class ServizioAvvisiEmailComunicazioni implements AvvisiEmailComunicazioni {

    private static final String NOME_NON_DISPONIBILE = "Destinatario non disponibile";

    private static final Comparator<AvvisoEmail> PER_NOME =
            Comparator.comparing(AvvisoEmail::nomeVisualizzato, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(AvvisoEmail::destinatarioId);

    private final CodaAvvisiEmail coda;
    private final NomiAccountApi nomiAccount;
    private final ApplicationEventPublisher eventi;
    private final Clock clock;

    ServizioAvvisiEmailComunicazioni(CodaAvvisiEmail coda, NomiAccountApi nomiAccount,
            ApplicationEventPublisher eventi, Clock clock) {
        this.coda = coda;
        this.nomiAccount = nomiAccount;
        this.eventi = eventi;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<AvvisoEmail> elenco(IdentitaAutenticata attore, UUID comunicazioneId) {
        RegoleAccessoComunicazione.verificaBanco(attore);
        return avvisiConNomi(comunicazioneId);
    }

    /** Aggiornamento e lettura nella stessa transazione: il Banco vede subito gli avvisi tornati in coda. */
    @Override
    @Transactional
    public RipetizioneAvvisiEmail ripeti(IdentitaAutenticata attore, UUID comunicazioneId) {
        RegoleAccessoComunicazione.verificaBanco(attore);
        int rimessi = coda.rimettiInCoda(comunicazioneId, clock.instant());
        if (rimessi > 0) {
            eventi.publishEvent(new AvvisiEmailAccodati(comunicazioneId));
        }
        return new RipetizioneAvvisiEmail(rimessi, avvisiConNomi(comunicazioneId));
    }

    private List<AvvisoEmail> avvisiConNomi(UUID comunicazioneId) {
        List<AvvisoDestinatario> avvisi = coda.avvisi(comunicazioneId)
                .orElseThrow(RisorsaComunicazioniNonTrovataException::new);
        if (avvisi.isEmpty()) {
            return List.of();
        }
        Set<UUID> destinatari = avvisi.stream().map(AvvisoDestinatario::destinatarioId).collect(Collectors.toSet());
        Map<UUID, String> nomi = nomiAccount.nomiVisualizzati(destinatari);
        return avvisi.stream()
                .map(avviso -> new AvvisoEmail(avviso.destinatarioId(),
                        nomi.getOrDefault(avviso.destinatarioId(), NOME_NON_DISPONIBILE), avviso.stato(),
                        avviso.tentativi(), avviso.aggiornatoIl()))
                .sorted(PER_NOME)
                .toList();
    }
}
