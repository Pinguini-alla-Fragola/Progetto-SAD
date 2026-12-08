package it.unina.picus.comunicazioni.interno.persistenza;

import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi.RichiestaAnnullata;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.AvvisoOperativo;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import it.unina.picus.comunicazioni.api.RiferimentoPratica;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAvvisi;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Avvisi operativi nel database condiviso; i conflitti sugli indici unici rendono idempotenti le scritture degli
 * eventi che si possono ripetere.
 */
@Repository
class ArchivioAvvisiJpa implements ArchivioAvvisi {
    /** Tipi letti dalle sezioni Richieste e Disponibilità tramite {@code /api/avvisi}. */
    private static final List<String> TIPI_ELENCO = List.of(TipoAvviso.RICHIESTA_DISPONIBILITA.name(),
            TipoAvviso.CONTATTO_RITIRATO.name(), TipoAvviso.RISPOSTA_TARDIVA.name(),
            TipoAvviso.RICHIESTA_ANNULLATA.name());

    private final EntityManager entityManager;

    ArchivioAvvisiJpa(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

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

    /** Senza un bersaglio esplicito il conflitto vale per ogni indice unico: rifiuto, accordo e annullamento. */
    private void registraSullaPratica(TipoAvviso tipo, RiferimentoPratica pratica, UUID destinatarioId,
            Instant istante) {
        entityManager.createNativeQuery("""
                insert into comunicazioni_avvisi_operativi
                    (id, richiesta_id, destinatario_id, tipo, registrato_il, nome_misura, comune_codice)
                values (:id, :richiesta, :destinatario, :tipo, :istante, :misura, :comune)
                on conflict do nothing
                """).setParameter("id", UUID.randomUUID()).setParameter("richiesta", pratica.richiestaId())
                .setParameter("destinatario", destinatarioId).setParameter("tipo", tipo.name())
                .setParameter("istante", istante).setParameter("misura", pratica.nomeMisura())
                .setParameter("comune", pratica.comuneCodice()).executeUpdate();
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

    @Override
    public void registraComunicazione(UUID comunicazioneId, TipoAvviso tipo, Instant istante) {
        entityManager.createNativeQuery("""
                insert into comunicazioni_avvisi_operativi
                    (id, destinatario_id, tipo, registrato_il, comunicazione_id)
                select gen_random_uuid(), destinatario_id, :tipo, :istante, comunicazione_id
                  from comunicazioni_destinatari
                 where comunicazione_id = :comunicazione
                on conflict do nothing
                """).setParameter("tipo", tipo.name()).setParameter("istante", istante)
                .setParameter("comunicazione", comunicazioneId).executeUpdate();
    }

    /** L'indice unico su comunicazione e destinatario tiene una sola notifica a testa, anche dopo più promemoria. */
    @Override
    public int sollecitaComunicazione(UUID comunicazioneId, Set<UUID> destinatari, TipoAvviso tipo, Instant istante) {
        return entityManager.createNativeQuery("""
                insert into comunicazioni_avvisi_operativi
                    (id, destinatario_id, tipo, registrato_il, comunicazione_id)
                select gen_random_uuid(), destinatario_id, :tipo, :istante, comunicazione_id
                  from comunicazioni_destinatari
                 where comunicazione_id = :comunicazione and confermata_il is null
                   and destinatario_id in (:destinatari)
                on conflict (comunicazione_id, destinatario_id) where comunicazione_id is not null
                do update set letta_il = null, registrato_il = excluded.registrato_il
                """).setParameter("tipo", tipo.name()).setParameter("istante", istante)
                .setParameter("comunicazione", comunicazioneId).setParameter("destinatari", destinatari)
                .executeUpdate();
    }

    @Override
    public void segnaLettaComunicazione(UUID comunicazioneId, UUID destinatarioId, Instant istante) {
        entityManager.createNativeQuery("""
                update comunicazioni_avvisi_operativi set letta_il = :istante
                 where comunicazione_id = :comunicazione and destinatario_id = :destinatario and letta_il is null
                """).setParameter("istante", istante).setParameter("comunicazione", comunicazioneId)
                .setParameter("destinatario", destinatarioId).executeUpdate();
    }

    @Override
    public List<AvvisoOperativo> elencoPer(UUID destinatarioId) {
        return entityManager.createQuery("""
                select a from AvvisoOperativoJpa a where a.destinatarioId = :account and a.tipo in :tipi
                order by a.registratoIl, a.id
                """, AvvisoOperativoJpa.class).setParameter("account", destinatarioId)
                .setParameter("tipi", TIPI_ELENCO)
                .getResultList().stream().map(AvvisoOperativoJpa::aDto).toList();
    }
}
