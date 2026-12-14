package it.unina.picus.comunicazioni.interno.persistenza;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi.RichiestaAnnullata;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.AvvisoOperativo;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.EsitoAzioneNotificata;
import it.unina.picus.comunicazioni.api.NotificheAssistentiApi.AzioneDaNotificare;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.Notifica;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import it.unina.picus.comunicazioni.api.RiferimentoPratica;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAnnullamenti;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAvvisi;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioNotifiche;
import it.unina.picus.comunicazioni.interno.dominio.FiltroNotifiche;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.shared.QueryHql;
import it.unina.picus.shared.RicercaTestuale;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;

/**
 * La tabella degli avvisi operativi, unica fonte degli avvisi delle pratiche, delle notifiche del centro notifiche e
 * degli avvisi di annullamento. Le scritture sono SQL nativo, perché i conflitti sugli indici unici rendono idempotenti
 * gli eventi che si possono ripetere; le letture passano da {@link AvvisoOperativoJpa}, la stessa proiezione per i tre
 * modelli. Tutto passa dall'{@link EntityManager}: prima di ogni istruzione Hibernate scrive le righe della stessa
 * transazione a cui l'avviso si riferisce, come contatti e comunicazioni.
 *
 * <p>Ogni lettura è limitata al destinatario e ai tipi cercati: l'elenco delle notifiche scorre l'indice per
 * destinatario e istante, i conteggi delle non lette l'indice parziale delle notifiche senza lettura, gli
 * annullamenti l'indice parziale per destinatario e istante (V68).
 */
@Repository
class ArchivioAvvisiOperativiJpa implements ArchivioAvvisi, ArchivioNotifiche, ArchivioAnnullamenti {

    /**
     * Tipi letti dalla sezione Disponibilità tramite {@code /api/avvisi}. Gli annullamenti hanno il loro elenco
     * paginato ({@code /api/avvisi/annullamenti}) e le notifiche il centro notifiche.
     */
    private static final List<String> TIPI_ELENCO = List.of(TipoAvviso.RICHIESTA_DISPONIBILITA.name(),
            TipoAvviso.CONTATTO_RITIRATO.name(), TipoAvviso.RISPOSTA_TARDIVA.name());

    /**
     * Condizione scritta nel testo e non come parametro, così il piano usa l'indice parziale delle non lette. Un'azione
     * da confermare scaduta non conta più tra le non lette: non c'è più niente da fare.
     */
    private static final String NON_LETTE = " and a.lettaIl is null"
            + " and (a.azioneScadeIl is null or a.azioneScadeIl > current_timestamp)";
    private static final String DEL_DESTINATARIO = " where a.destinatarioId = :destinatario and a.tipo in :tipi";

    private static final String DA_LEGGERE = "a.lettaIl is null";
    private static final String APPUNTAMENTO_PERSO = "a.appuntamentoIl is not null";

    /** Prima chiave dei blocchi consultivi sui passaggi del trimestre; la seconda è anno per dieci più trimestre. */
    private static final int BLOCCO_TRIMESTRI = 383;

    private final EntityManager entityManager;

    ArchivioAvvisiOperativiJpa(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    // Avvisi delle pratiche e delle comunicazioni (ArchivioAvvisi)

    @Override
    public void registraDisponibilita(RiferimentoPratica pratica, UUID contattoId, UUID destinatarioId,
            Instant istante) {
        registraAvvisoContatto(TipoAvviso.RICHIESTA_DISPONIBILITA, pratica, contattoId, destinatarioId, istante);
    }

    @Override
    public void registraRitiro(RiferimentoPratica pratica, UUID contattoId, UUID destinatarioId, Instant istante) {
        registraAvvisoContatto(TipoAvviso.CONTATTO_RITIRATO, pratica, contattoId, destinatarioId, istante);
    }

    @Override
    public void registraRispostaTardiva(RiferimentoPratica pratica, UUID contattoId, UUID destinatarioId,
            Instant istante) {
        registraAvvisoContatto(TipoAvviso.RISPOSTA_TARDIVA, pratica, contattoId, destinatarioId, istante);
    }

    private void registraAvvisoContatto(TipoAvviso tipo, RiferimentoPratica pratica, UUID contattoId,
            UUID destinatarioId, Instant istante) {
        entityManager.createNativeQuery("""
                insert into comunicazioni_avvisi_operativi
                    (id, richiesta_id, contatto_id, destinatario_id, tipo, registrato_il, nome_misura, comune_codice)
                values (:id, :richiesta, :contatto, :destinatario, :tipo, :istante, :misura, :comune)
                on conflict (contatto_id, tipo) do nothing
                """).setParameter("id", UUID.randomUUID()).setParameter("richiesta", pratica.richiestaId())
                .setParameter("contatto", contattoId).setParameter("destinatario", destinatarioId)
                .setParameter("tipo", tipo.name()).setParameter("istante", istante)
                .setParameter("misura", pratica.nomeMisura()).setParameter("comune", pratica.comuneCodice())
                .executeUpdate();
    }

    /** Con i riferimenti che l'elenco degli annullamenti mostra e filtra (V68). */
    @Override
    public void registraAnnullamento(RichiestaAnnullata richiesta, UUID destinatarioId, Instant istante) {
        entityManager.createNativeQuery("""
                insert into comunicazioni_avvisi_operativi
                    (id, richiesta_id, destinatario_id, tipo, registrato_il, nome_misura, comune_codice,
                     tipo_destinatario, inviata_il, titolare_id, appuntamento_il)
                values (:id, :richiesta, :destinatario, :tipo, :istante, :misura, :comune,
                        :tipoDestinatario, :inviata, :titolare, :appuntamento)
                on conflict do nothing
                """).setParameter("id", UUID.randomUUID()).setParameter("richiesta", richiesta.richiestaId())
                .setParameter("destinatario", destinatarioId).setParameter("tipo", TipoAvviso.RICHIESTA_ANNULLATA.name())
                .setParameter("istante", istante).setParameter("misura", richiesta.nomeMisura())
                .setParameter("comune", richiesta.comuneCodice())
                .setParameter("tipoDestinatario", richiesta.destinatario() == null ? null : richiesta.destinatario().name())
                .setParameter("inviata", richiesta.inviataIl()).setParameter("titolare", richiesta.titolareId())
                .setParameter("appuntamento", richiesta.appuntamentoIl()).executeUpdate();
    }

    @Override
    public void registraEsito(TipoAvviso tipo, RiferimentoPratica pratica, Collection<UUID> destinatari,
            Instant istante) {
        for (UUID destinatarioId : destinatari) {
            registraSullaPratica(tipo, pratica, destinatarioId, istante);
        }
    }

    /**
     * Senza un bersaglio esplicito il conflitto vale per ogni indice unico: rifiuto, accordo e annullamento. Proposte,
     * assensi e accordi conservano la data dell'appuntamento, che l'avviso sul telefono mostra.
     */
    private void registraSullaPratica(TipoAvviso tipo, RiferimentoPratica pratica, UUID destinatarioId,
            Instant istante) {
        entityManager.createNativeQuery("""
                insert into comunicazioni_avvisi_operativi
                    (id, richiesta_id, destinatario_id, tipo, registrato_il, nome_misura, comune_codice,
                     appuntamento_il)
                values (:id, :richiesta, :destinatario, :tipo, :istante, :misura, :comune, :appuntamento)
                on conflict do nothing
                """).setParameter("id", UUID.randomUUID()).setParameter("richiesta", pratica.richiestaId())
                .setParameter("destinatario", destinatarioId).setParameter("tipo", tipo.name())
                .setParameter("istante", istante).setParameter("misura", pratica.nomeMisura())
                .setParameter("comune", pratica.comuneCodice())
                .setParameter("appuntamento", pratica.appuntamentoIl()).executeUpdate();
    }

    @Override
    public void registraSchedeComplete(int anno, int trimestre, Collection<UUID> destinatari, Instant istante) {
        for (UUID destinatarioId : destinatari) {
            entityManager.createNativeQuery("""
                    insert into comunicazioni_avvisi_operativi
                        (id, destinatario_id, tipo, registrato_il, anno, trimestre)
                    values (:id, :destinatario, 'SCHEDE_TRIMESTRE_COMPLETE', :istante, :anno, :trimestre)
                    on conflict do nothing
                    """).setParameter("id", UUID.randomUUID()).setParameter("destinatario", destinatarioId)
                    .setParameter("istante", istante).setParameter("anno", anno)
                    .setParameter("trimestre", trimestre).executeUpdate();
        }
    }

    /**
     * Il blocco consultivo vale fino alla fine della transazione ed è per trimestre: passaggi di trimestri diversi non
     * si attendono. Un trimestre senza passaggi registrati vale progressivo zero.
     */
    @Override
    public boolean registraPassaggioTrimestre(TipoAvviso tipo, int anno, int trimestre, int progressivo,
            Collection<UUID> destinatari, Instant istante) {
        entityManager.createNativeQuery("select cast(pg_advisory_xact_lock(:classe, :chiave) as text)")
                .setParameter("classe", BLOCCO_TRIMESTRI).setParameter("chiave", anno * 10 + trimestre)
                .getSingleResult();
        Number ultimo = (Number) entityManager.createNativeQuery("""
                select coalesce(max(progressivo), 0) from comunicazioni_avvisi_operativi
                 where anno = :anno and trimestre = :trimestre
                   and tipo in ('SCHEDE_TRIMESTRE_COMPLETE', 'SCHEDE_TRIMESTRE_RIAPERTO')
                """).setParameter("anno", anno).setParameter("trimestre", trimestre).getSingleResult();
        if (progressivo <= ultimo.intValue()) {
            return false;
        }
        for (UUID destinatarioId : destinatari) {
            entityManager.createNativeQuery("""
                    insert into comunicazioni_avvisi_operativi
                        (id, destinatario_id, tipo, registrato_il, anno, trimestre, progressivo)
                    values (:id, :destinatario, :tipo, :istante, :anno, :trimestre, :progressivo)
                    on conflict do nothing
                    """).setParameter("id", UUID.randomUUID()).setParameter("destinatario", destinatarioId)
                    .setParameter("tipo", tipo.name()).setParameter("istante", istante).setParameter("anno", anno)
                    .setParameter("trimestre", trimestre).setParameter("progressivo", progressivo).executeUpdate();
        }
        return true;
    }

    /** I destinatari arrivano dal chiamante: questa classe non legge la tabella dei destinatari. */
    @Override
    public void registraComunicazione(UUID comunicazioneId, Set<UUID> destinatari, TipoAvviso tipo,
            Instant istante) {
        if (destinatari.isEmpty()) {
            return;
        }
        entityManager.createNativeQuery("""
                insert into comunicazioni_avvisi_operativi
                    (id, destinatario_id, tipo, registrato_il, comunicazione_id)
                select gen_random_uuid(), destinatario, :tipo, :istante, :comunicazione
                  from unnest(:destinatari) destinatario
                on conflict do nothing
                """).setParameter("tipo", tipo.name()).setParameter("istante", istante)
                .setParameter("comunicazione", comunicazioneId).setParameter("destinatari", comeArray(destinatari))
                .executeUpdate();
    }

    /** Un solo parametro di tipo array, qualunque sia il numero di destinatari. */
    private static UUID[] comeArray(Set<UUID> destinatari) {
        return destinatari.toArray(UUID[]::new);
    }

    /** L'indice unico su comunicazione e destinatario tiene una sola notifica a testa, anche dopo più promemoria. */
    @Override
    public int sollecitaComunicazione(UUID comunicazioneId, Set<UUID> destinatari, TipoAvviso tipo, Instant istante) {
        if (destinatari.isEmpty()) {
            return 0;
        }
        return entityManager.createNativeQuery("""
                insert into comunicazioni_avvisi_operativi
                    (id, destinatario_id, tipo, registrato_il, comunicazione_id)
                select gen_random_uuid(), destinatario, :tipo, :istante, :comunicazione
                  from unnest(:destinatari) destinatario
                on conflict (comunicazione_id, destinatario_id) where comunicazione_id is not null
                do update set letta_il = null, registrato_il = excluded.registrato_il, da_inviare = true
                """).setParameter("tipo", tipo.name()).setParameter("istante", istante)
                .setParameter("comunicazione", comunicazioneId).setParameter("destinatari", comeArray(destinatari))
                .executeUpdate();
    }

    @Override
    public Set<UUID> sollecitatiDal(UUID comunicazioneId, Set<UUID> destinatari, Instant dal) {
        if (destinatari.isEmpty()) {
            return Set.of();
        }
        List<UUID> sollecitati = entityManager.createQuery("""
                select a.destinatarioId from AvvisoOperativoJpa a, ComunicazioneJpa c
                 where c.id = :comunicazione and a.comunicazioneId = c.id and a.destinatarioId in :destinatari
                   and a.registratoIl >= :dal and a.registratoIl > c.inviataIl
                """, UUID.class).setParameter("comunicazione", comunicazioneId)
                .setParameter("destinatari", destinatari).setParameter("dal", dal).getResultList();
        return Set.copyOf(sollecitati);
    }

    @Override
    public void segnaLettaComunicazione(UUID comunicazioneId, UUID destinatarioId, Instant istante) {
        entityManager.createQuery("""
                update AvvisoOperativoJpa a set a.lettaIl = :istante
                 where a.comunicazioneId = :comunicazione and a.destinatarioId = :destinatario and a.lettaIl is null
                """).setParameter("istante", istante).setParameter("comunicazione", comunicazioneId)
                .setParameter("destinatario", destinatarioId).executeUpdate();
    }

    @Override
    public boolean registraAzione(AzioneDaNotificare azione) {
        return entityManager.createNativeQuery("""
                insert into comunicazioni_avvisi_operativi
                    (id, destinatario_id, tipo, registrato_il, azione_id, azione_tipo, azione_etichetta,
                     azione_completa, azione_riepilogo, azione_assistente, azione_scade_il)
                values (:id, :destinatario, 'AZIONE_ASSISTENTE', :istante, :azione, :tipo, :etichetta, :completa,
                        :riepilogo, :assistente, :scade)
                on conflict (azione_id) where azione_id is not null do nothing
                """).setParameter("id", UUID.randomUUID()).setParameter("destinatario", azione.destinatarioId())
                .setParameter("istante", azione.preparataIl()).setParameter("azione", azione.azioneId())
                .setParameter("tipo", azione.tipo()).setParameter("etichetta", azione.etichetta())
                .setParameter("completa", azione.completa()).setParameter("riepilogo", azione.riepilogo())
                .setParameter("assistente", azione.assistente()).setParameter("scade", azione.scadeIl())
                .executeUpdate() == 1;
    }

    @Override
    public UUID concludiAzione(UUID azioneId, EsitoAzioneNotificata esito, Instant istante) {
        List<UUID> destinatari = entityManager.createQuery("""
                select a.destinatarioId from AvvisoOperativoJpa a where a.azioneId = :azione and a.azioneEsito is null
                """, UUID.class).setParameter("azione", azioneId).getResultList();
        if (destinatari.isEmpty()) {
            return null;
        }
        int aggiornate = entityManager.createNativeQuery("""
                update comunicazioni_avvisi_operativi
                   set azione_esito = :esito, letta_il = coalesce(letta_il, :istante), da_inviare = false
                 where azione_id = :azione and azione_esito is null
                """).setParameter("esito", esito.name()).setParameter("istante", istante)
                .setParameter("azione", azioneId).executeUpdate();
        return aggiornate == 0 ? null : destinatari.getFirst();
    }

    /** Legge i più recenti dall'indice per destinatario e istante, poi li rimette in ordine di registrazione. */
    @Override
    public List<AvvisoOperativo> elencoPer(UUID destinatarioId) {
        List<AvvisoOperativo> recenti = new ArrayList<>(entityManager.createQuery("""
                select a from AvvisoOperativoJpa a where a.destinatarioId = :account and a.tipo in :tipi
                order by a.registratoIl desc, a.id desc
                """, AvvisoOperativoJpa.class).setParameter("account", destinatarioId)
                .setParameter("tipi", TIPI_ELENCO)
                .setMaxResults(MASSIMO_ELENCO)
                .getResultList().stream().map(AvvisoOperativoJpa::aDto).toList());
        Collections.reverse(recenti);
        return List.copyOf(recenti);
    }

    @Override
    public List<AvvisoOperativo> richiesteDisponibilita(UUID destinatarioId, Collection<UUID> contattoIds) {
        if (contattoIds.isEmpty()) {
            return List.of();
        }
        return entityManager.createQuery("""
                select a from AvvisoOperativoJpa a
                 where a.destinatarioId = :account and a.tipo = :tipo and a.contattoId in :contatti
                 order by a.registratoIl, a.id
                """, AvvisoOperativoJpa.class).setParameter("account", destinatarioId)
                .setParameter("tipo", TipoAvviso.RICHIESTA_DISPONIBILITA.name())
                .setParameter("contatti", Set.copyOf(contattoIds))
                .getResultList().stream().map(AvvisoOperativoJpa::aDto).toList();
    }

    // Centro notifiche (ArchivioNotifiche)

    @Override
    @Transactional(readOnly = true)
    public List<Notifica> elenco(UUID destinatarioId, FiltroNotifiche filtro, Paginazione pagina) {
        String query = QueryHql.componi("select a from AvvisoOperativoJpa a", DEL_DESTINATARIO,
                filtro.soloNonLette() ? NON_LETTE : "", " order by a.registratoIl desc, a.id desc");
        return entityManager.createQuery(query, AvvisoOperativoJpa.class)
                .setParameter("destinatario", destinatarioId).setParameter("tipi", nomi(filtro))
                .setFirstResult(pagina.primo()).setMaxResults(pagina.dimensione())
                .getResultList().stream().map(AvvisoOperativoJpa::aNotifica).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public long conta(UUID destinatarioId, FiltroNotifiche filtro) {
        String query = QueryHql.componi("select count(a) from AvvisoOperativoJpa a", DEL_DESTINATARIO,
                filtro.soloNonLette() ? NON_LETTE : "");
        return entityManager.createQuery(query, Long.class)
                .setParameter("destinatario", destinatarioId).setParameter("tipi", nomi(filtro))
                .getSingleResult();
    }

    @Override
    @Transactional
    public boolean segnaLetta(UUID destinatarioId, UUID notificaId, Instant istante) {
        return entityManager.createQuery("""
                update AvvisoOperativoJpa a set a.lettaIl = coalesce(a.lettaIl, :istante)
                 where a.id = :notifica and a.destinatarioId = :destinatario and a.tipo in :tipi
                """).setParameter("istante", istante).setParameter("notifica", notificaId)
                .setParameter("destinatario", destinatarioId).setParameter("tipi", nomi(FiltroNotifiche.TUTTE))
                .executeUpdate() == 1;
    }

    @Override
    @Transactional
    public int segnaTutteLette(UUID destinatarioId, FiltroNotifiche filtro, Instant fino, Instant istante) {
        return entityManager.createQuery("""
                update AvvisoOperativoJpa a set a.lettaIl = :istante
                 where a.destinatarioId = :destinatario and a.tipo in :tipi and a.lettaIl is null
                   and a.registratoIl <= :fino
                """).setParameter("istante", istante).setParameter("destinatario", destinatarioId)
                .setParameter("tipi", nomi(filtro)).setParameter("fino", fino)
                .executeUpdate();
    }

    private static List<String> nomi(FiltroNotifiche filtro) {
        return filtro.tipi().stream().map(TipoAvviso::name).toList();
    }

    // Avvisi di annullamento (ArchivioAnnullamenti)

    @Override
    public ConteggiAnnullamenti conta(UUID destinatarioId, List<ParolaCercata> parole) {
        Condizioni condizioni = new Condizioni(destinatarioId, parole);
        Object[] riga = condizioni.parametri(entityManager.createQuery(QueryHql.componi(
                "select count(a), coalesce(sum(case when ", DA_LEGGERE, " then 1 else 0 end), 0),",
                " coalesce(sum(case when ", APPUNTAMENTO_PERSO, " then 1 else 0 end), 0)",
                " from AvvisoOperativoJpa a where ", condizioni.clausola()), Object[].class)).getSingleResult();
        return new ConteggiAnnullamenti(numero(riga[0]), numero(riga[1]), numero(riga[2]));
    }

    @Override
    public List<AvvisoAnnullamento> pagina(UUID destinatarioId, List<ParolaCercata> parole, FiltroAnnullamenti filtro,
            Paginazione pagina) {
        Condizioni condizioni = new Condizioni(destinatarioId, parole);
        String voce = filtro == null ? "" : " and " + switch (filtro) {
            case DA_LEGGERE -> DA_LEGGERE;
            case APPUNTAMENTO_PERSO -> APPUNTAMENTO_PERSO;
        };
        return condizioni.parametri(entityManager.createQuery(QueryHql.componi(
                        "select a from AvvisoOperativoJpa a where ", condizioni.clausola(), voce,
                        " order by a.registratoIl desc, a.id desc"), AvvisoOperativoJpa.class))
                .setFirstResult(pagina.primo())
                .setMaxResults(pagina.dimensione())
                .getResultList().stream().map(AvvisoOperativoJpa::aAnnullamento).toList();
    }

    private static long numero(Object valore) {
        return ((Number) valore).longValue();
    }

    /**
     * Perimetro dell'account e parole cercate: ogni parola diventa un'alternativa tra la misura conservata
     * nell'avviso e i comuni, le OPT e i destinatari che la contengono. I nomi dei parametri sono scritti qui, i
     * valori arrivano a parte.
     */
    private static final class Condizioni {
        private final StringBuilder clausola = new StringBuilder("a.destinatarioId = :destinatario and a.tipo = :tipo");
        private final Map<String, Object> valori = new HashMap<>();

        Condizioni(UUID destinatarioId, List<ParolaCercata> parole) {
            valori.put("destinatario", destinatarioId);
            valori.put("tipo", TipoAvviso.RICHIESTA_ANNULLATA.name());
            for (int indice = 0; indice < parole.size(); indice++) {
                ParolaCercata parola = parole.get(indice);
                List<String> alternative = new ArrayList<>();
                alternative.add(RicercaTestuale.contiene("a.nomeMisura", "misura" + indice));
                valori.put("misura" + indice, RicercaTestuale.modello(parola.parola()));
                aggiungi(alternative, "a.comuneCodice in :comuni" + indice, "comuni" + indice, parola.comuni());
                aggiungi(alternative, "a.titolareId in :opt" + indice, "opt" + indice, parola.opt());
                aggiungi(alternative, "a.tipoDestinatario in :destinatari" + indice, "destinatari" + indice,
                        parola.destinatari());
                clausola.append(" and (").append(String.join(" or ", alternative)).append(')');
            }
        }

        String clausola() {
            return clausola.toString();
        }

        <T> TypedQuery<T> parametri(TypedQuery<T> query) {
            valori.forEach(query::setParameter);
            return query;
        }

        private void aggiungi(List<String> alternative, String condizione, String nome, Set<?> ammessi) {
            if (!ammessi.isEmpty()) {
                alternative.add(condizione);
                valori.put(nome, ammessi);
            }
        }
    }
}
