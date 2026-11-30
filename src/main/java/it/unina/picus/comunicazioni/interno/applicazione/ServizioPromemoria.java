package it.unina.picus.comunicazioni.interno.applicazione;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoDestinatari;
import it.unina.picus.comunicazioni.api.PromemoriaApi;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioComunicazioni;
import it.unina.picus.comunicazioni.interno.dominio.NuovaComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.NuovaComunicazione.MetadatiPromemoria;
import it.unina.picus.comunicazioni.interno.dominio.PlateaDestinatari;
import it.unina.picus.comunicazioni.interno.dominio.RegolaDestinatari;
import it.unina.picus.comunicazioni.interno.dominio.RegoleAccessoComunicazione;
import it.unina.picus.monitoraggio.api.InviiTrimestraliApi;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.api.RettificheApi.TipoInvio;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Profile("!skeleton")
@Transactional(readOnly = true)
class ServizioPromemoria implements PromemoriaApi {
    private final DestinatariComunicazione destinatari;
    private final InviiTrimestraliApi invii;
    private final ArchivioComunicazioni comunicazioni;
    private final Clock clock;

    ServizioPromemoria(DestinatariComunicazione destinatari, InviiTrimestraliApi invii,
            ArchivioComunicazioni comunicazioni, Clock clock) {
        this.destinatari = destinatari;
        this.invii = invii;
        this.comunicazioni = comunicazioni;
        this.clock = clock;
    }

    @Override
    @Transactional
    public PromemoriaInviato invia(IdentitaAutenticata attore, DatiPromemoria dati) {
        RegoleAccessoComunicazione.verificaBanco(attore);
        var periodo = periodo(dati.anno(), dati.trimestre());
        if (dati.scadenza() == null || dati.scadenza().getYear() < 1 || dati.scadenza().getYear() > 9999) {
            throw campo("scadenza", "Indica la data di scadenza");
        }
        var selezione = dati.destinatariTipo();
        var lista = risolvi(dati.datiRichiesti(), periodo, selezione, dati.gruppo());
        if (lista.isEmpty()) {
            throw campo("destinatariTipo", "Nessun account attivo corrisponde alla selezione");
        }
        boolean schede = dati.datiRichiesti() == DatiRichiesti.SCHEDE;
        String nomePeriodo = periodo.numero() + "° trimestre " + periodo.anno();
        String titolo = (schede ? "Promemoria scheda trimestrale" : "Promemoria conteggi trimestrali")
                + " · " + nomePeriodo;
        String testo = (schede ? "Invia la scheda personale" : "Invia i conteggi OPT")
                + " per il " + nomePeriodo + " entro il " + dati.scadenza().format(DateTimeFormatter.ofPattern("dd/MM/uuuu"))
                + " dall'area Monitoraggio di PICUS.";
        var tipo = schede ? TipoComunicazione.PROMEMORIA_SCHEDE : TipoComunicazione.PROMEMORIA_CONTEGGI;
        var id = UUID.randomUUID();
        var istante = clock.instant();
        var metadati = new MetadatiPromemoria(tipo, periodo.anno(), periodo.numero(), dati.scadenza());
        comunicazioni.registra(new NuovaComunicazione(id, attore.accountId(), titolo, testo, base(selezione),
                istante, lista.stream().map(Destinatario::id).collect(Collectors.toUnmodifiableSet()), List.of(), metadati));
        return new PromemoriaInviato(id, titolo, istante, selezione, lista.size(), tipo,
                new Periodo(periodo.anno(), periodo.numero()), dati.scadenza());
    }

    @Override
    public List<Destinatario> destinatari(IdentitaAutenticata attore, DatiRichiesti datiRichiesti, Integer anno,
            Integer trimestre, Selezione destinatariTipo, List<UUID> gruppo) {
        RegoleAccessoComunicazione.verificaBanco(attore);
        return risolvi(datiRichiesti, periodo(anno, trimestre), destinatariTipo, gruppo);
    }

    private List<Destinatario> risolvi(DatiRichiesti dati, Trimestre periodo, Selezione selezione, List<UUID> gruppo) {
        if (dati == null) {
            throw campo("datiRichiesti", "Scegli SCHEDE o CONTEGGI");
        }
        if (selezione == null) {
            throw campo("destinatariTipo", "Scegli una platea di destinatari");
        }
        var platea = PlateaDestinatari.di(base(selezione));
        var tipo = TipoInvio.valueOf(dati.name());
        if (platea.ruolo() != tipo.ruolo()) {
            throw campo("destinatariTipo", "Scegli destinatari coerenti con la rendicontazione");
        }
        var attivi = destinatari.attivi(platea);
        boolean gruppoSelezionato = selezione == Selezione.GRUPPO_OPERATORI || selezione == Selezione.GRUPPO_OPT;
        if (gruppoSelezionato) {
            if (gruppo != null && (gruppo.size() > RegolaDestinatari.MASSIMO_GRUPPO || gruppo.contains(null))) {
                throw campo("gruppo", "Indica un gruppo di account valido");
            }
            Set<UUID> scelti = gruppo == null ? Set.of() : Set.copyOf(gruppo);
            var risolti = attivi.stream().filter(a -> scelti.contains(a.id()))
                    .map(a -> new Destinatario(a.id(), a.nomeVisualizzato())).toList();
            if (risolti.size() != scelti.size()) {
                throw campo("gruppo", "Il gruppo può contenere soltanto account attivi del ruolo previsto");
            }
            return risolti;
        }
        if (gruppo != null && !gruppo.isEmpty()) {
            throw campo("gruppo", "Indica il gruppo soltanto per una selezione manuale");
        }
        Set<UUID> giaInviato = switch (selezione) {
            case SENZA_SCHEDA, SENZA_CONTEGGI -> invii.accountConInvio(tipo, periodo);
            default -> Set.of();
        };
        return attivi.stream().filter(a -> !giaInviato.contains(a.id()))
                .map(a -> new Destinatario(a.id(), a.nomeVisualizzato())).toList();
    }

    private static TipoDestinatari base(Selezione selezione) {
        return switch (selezione) {
            case TUTTI_GLI_OPERATORI -> TipoDestinatari.TUTTI_GLI_OPERATORI;
            case GRUPPO_OPERATORI, SENZA_SCHEDA -> TipoDestinatari.GRUPPO_OPERATORI;
            case TUTTE_LE_OPT -> TipoDestinatari.TUTTE_LE_OPT;
            case GRUPPO_OPT, SENZA_CONTEGGI -> TipoDestinatari.GRUPPO_OPT;
        };
    }

    private static Trimestre periodo(Integer anno, Integer trimestre) {
        if (anno == null || anno < 1 || anno > 9999) {
            throw campo("anno", "Indica un anno valido");
        }
        if (trimestre == null || trimestre < 1 || trimestre > 4) {
            throw campo("trimestre", "Indica un trimestre valido");
        }
        return new Trimestre(anno, trimestre);
    }

    private static DatiComunicazioneNonValidiException campo(String campo, String messaggio) {
        return new DatiComunicazioneNonValidiException(Map.of(campo, messaggio));
    }
}
