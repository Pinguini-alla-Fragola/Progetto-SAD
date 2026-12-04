package it.unina.picus.comunicazioni.interno.persistenza;

import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi.RichiestaAnnullata;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.AvvisoOperativo;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAvvisi;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Avvisi operativi nel database condiviso; i conflitti sugli indici unici rendono idempotenti le scritture. */
@Repository
class ArchivioAvvisiJpa implements ArchivioAvvisi {
    private final EntityManager entityManager;

    ArchivioAvvisiJpa(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public void registraDisponibilita(UUID richiestaId, UUID contattoId, UUID destinatarioId, Instant istante) {
        registraAvvisoContatto(TipoAvviso.RICHIESTA_DISPONIBILITA, richiestaId, contattoId, destinatarioId, istante);
    }

    @Override
    public void registraRitiro(UUID richiestaId, UUID contattoId, UUID destinatarioId, Instant istante) {
        registraAvvisoContatto(TipoAvviso.CONTATTO_RITIRATO, richiestaId, contattoId, destinatarioId, istante);
    }

    @Override
    public void registraRispostaTardiva(UUID richiestaId, UUID contattoId, UUID destinatarioId, Instant istante) {
        registraAvvisoContatto(TipoAvviso.RISPOSTA_TARDIVA, richiestaId, contattoId, destinatarioId, istante);
    }

    private void registraAvvisoContatto(TipoAvviso tipo, UUID richiestaId, UUID contattoId, UUID destinatarioId,
            Instant istante) {
        entityManager.createNativeQuery("""
                insert into comunicazioni_avvisi_operativi
                    (id, richiesta_id, contatto_id, destinatario_id, tipo, registrato_il)
                values (:id, :richiesta, :contatto, :destinatario, :tipo, :istante)
                on conflict (contatto_id, tipo) do nothing
                """).setParameter("id", UUID.randomUUID()).setParameter("richiesta", richiestaId)
                .setParameter("contatto", contattoId).setParameter("destinatario", destinatarioId)
                .setParameter("tipo", tipo.name()).setParameter("istante", istante).executeUpdate();
    }

    @Override
    public void registraAnnullamento(RichiestaAnnullata richiesta, UUID destinatarioId, Instant istante) {
        entityManager.createNativeQuery("""
                insert into comunicazioni_avvisi_operativi
                    (id, richiesta_id, destinatario_id, tipo, registrato_il, nome_misura, comune_codice)
                values (:id, :richiesta, :destinatario, 'RICHIESTA_ANNULLATA', :istante, :misura, :comune)
                on conflict (richiesta_id, destinatario_id) where tipo = 'RICHIESTA_ANNULLATA' do nothing
                """).setParameter("id", UUID.randomUUID()).setParameter("richiesta", richiesta.richiestaId())
                .setParameter("destinatario", destinatarioId).setParameter("istante", istante)
                .setParameter("misura", richiesta.nomeMisura()).setParameter("comune", richiesta.comuneCodice())
                .executeUpdate();
    }

    @Override
    public List<AvvisoOperativo> elencoPer(UUID destinatarioId) {
        return entityManager.createQuery("""
                select a from AvvisoOperativoJpa a where a.destinatarioId = :account
                order by a.registratoIl, a.id
                """, AvvisoOperativoJpa.class).setParameter("account", destinatarioId)
                .getResultList().stream().map(AvvisoOperativoJpa::aDto).toList();
    }
}
