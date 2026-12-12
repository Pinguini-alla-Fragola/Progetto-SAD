package it.unina.picus.comunicazioni.interno.persistenza;

import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.comunicazioni.interno.dominio.ArchivioAperture;
import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.GruppoAperture;
import it.unina.picus.comunicazioni.interno.dominio.ImpostazioneMisurazione;
import it.unina.picus.comunicazioni.interno.dominio.RiepilogoAperture.ConteggiAperture;

/**
 * Misurazione delle aperture su PostgreSQL, con SQL esplicito. I conteggi crescono con un aggiornamento atomico della
 * riga della campagna, così caricamenti concorrenti non si perdono. Il conteggio di un invio blocca prima la voce di
 * coda e poi la campagna; spegnimento e pulizia bloccano le campagne nell'ordine del loro identificativo, così non si
 * bloccano a vicenda.
 */
@Repository
class ArchivioApertureJdbc implements ArchivioAperture {

    private final JdbcClient jdbc;

    ArchivioApertureJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public ImpostazioneMisurazione impostazione() {
        return jdbc.sql("""
                select attiva, versione_record, aggiornata_il
                  from comunicazioni_impostazioni_misurazione
                 where id = 1
                """)
                .query((riga, numero) -> new ImpostazioneMisurazione(riga.getBoolean("attiva"),
                        riga.getLong("versione_record"),
                        istante(riga.getObject("aggiornata_il", OffsetDateTime.class))))
                .single();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean misurazioneAttivaBloccata() {
        return jdbc.sql("select attiva from comunicazioni_impostazioni_misurazione where id = 1 for share")
                .query(Boolean.class)
                .single();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean aggiornaImpostazione(boolean attiva, long versioneRecord, UUID autoreId, Instant istante) {
        return jdbc.sql("""
                update comunicazioni_impostazioni_misurazione
                   set attiva = :attiva, versione_record = versione_record + 1, aggiornata_il = :istante,
                       aggiornata_da = :autore
                 where id = 1 and versione_record = :versione
                """)
                .param("attiva", attiva)
                .param("istante", istante(istante), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("autore", autoreId)
                .param("versione", versioneRecord)
                .update() == 1;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean invioGiaContato(UUID invioId) {
        return jdbc.sql("select invio_contato from comunicazioni_avvisi_email where invio_id = :invio")
                .param("invio", invioId)
                .query(Boolean.class)
                .optional()
                .orElse(false);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean campagnaRegistrata(UUID campagnaId) {
        return jdbc.sql("select exists (select 1 from comunicazioni_aperture_campagne where campagna_id = :campagna)")
                .param("campagna", campagnaId)
                .query(Boolean.class)
                .single();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Set<UUID> destinatariDellaCampagna(UUID campagnaId) {
        return Set.copyOf(jdbc.sql("""
                select destinatario_id from comunicazioni_avvisi_email where campagna_id = :campagna
                """)
                .param("campagna", campagnaId)
                .query(UUID.class)
                .list());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean campagnaGiaValutata(UUID invioId) {
        return jdbc.sql("select campagna_valutata from comunicazioni_avvisi_email where invio_id = :invio")
                .param("invio", invioId)
                .query(Boolean.class)
                .optional()
                .orElse(false);
    }

    /**
     * Una registrazione concorrente della stessa campagna aspetta il commit dell'altra e poi non inserisce nulla, né
     * segna le voci di coda: solo chi inserisce la campagna le segna, nella stessa istruzione.
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void registraCampagna(UUID campagnaId, GenereComunicazione genere, Optional<String> codice,
            Instant istante) {
        jdbc.sql("""
                with registrata as (
                    insert into comunicazioni_aperture_campagne (campagna_id, genere, codice, creata_il)
                    values (:campagna, :genere, :codice, :istante)
                    on conflict (campagna_id) do nothing
                    returning campagna_id)
                update comunicazioni_avvisi_email set campagna_valutata = true
                 where campagna_id in (select campagna_id from registrata)
                """)
                .param("campagna", campagnaId)
                .param("genere", genere.name())
                .param("codice", codice.orElse(null), Types.VARCHAR)
                .param("istante", istante(istante), Types.TIMESTAMP_WITH_TIMEZONE)
                .update();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<String> codiceCampagna(UUID campagnaId) {
        return jdbc.sql("""
                select codice from comunicazioni_aperture_campagne where campagna_id = :campagna and codice is not null
                """)
                .param("campagna", campagnaId)
                .query(String.class)
                .optional();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean codiceValido(UUID campagnaId, String codice) {
        return jdbc.sql("""
                select exists (select 1 from comunicazioni_aperture_campagne
                                where campagna_id = :campagna and codice = :codice)
                """)
                .param("campagna", campagnaId)
                .param("codice", codice)
                .query(Boolean.class)
                .single();
    }

    /**
     * La voce di coda si segna nella stessa istruzione: due conteggi concorrenti dello stesso avviso si mettono in fila
     * sulla sua riga e solo il primo la trova da contare. Un avviso senza voce di coda, che nella consegna non capita,
     * si conta lo stesso. Il mese segue il primo passaggio riuscito anche quando i conteggi arrivano fuori ordine.
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean contaInvio(UUID invioId, UUID campagnaId, Instant istante, LocalDate mese, Instant scadeIl) {
        return jdbc.sql("""
                with contato as (
                    update comunicazioni_avvisi_email set invio_contato = true
                     where invio_id = :invio and not invio_contato
                    returning invio_id)
                update comunicazioni_aperture_campagne
                   set invii = invii + 1,
                       mese = case when primo_passaggio_il is null or :istante < primo_passaggio_il
                                   then :mese else mese end,
                       primo_passaggio_il = least(coalesce(primo_passaggio_il, :istante), :istante),
                       scade_il = greatest(coalesce(scade_il, :scade), :scade)
                 where campagna_id = :campagna and codice is not null
                   and (exists (select 1 from contato)
                        or not exists (select 1 from comunicazioni_avvisi_email where invio_id = :invio))
                """)
                .param("invio", invioId)
                .param("istante", istante(istante), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("mese", mese)
                .param("scade", istante(scadeIl), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("campagna", campagnaId)
                .update() == 1;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean contaCaricamento(String codice, Instant istante, int soglia) {
        return jdbc.sql("""
                update comunicazioni_aperture_campagne set aperture = aperture + 1
                 where codice = :codice and invii >= :soglia
                   and primo_passaggio_il <= :istante and scade_il > :istante
                """)
                .param("codice", codice)
                .param("soglia", soglia)
                .param("istante", istante(istante), Types.TIMESTAMP_WITH_TIMEZONE)
                .update() == 1;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int chiudiTutteLeCampagne() {
        return jdbc.sql("""
                update comunicazioni_aperture_campagne set codice = null
                 where campagna_id in (select campagna_id from comunicazioni_aperture_campagne
                                        where codice is not null
                                        order by campagna_id
                                          for update)
                """)
                .update();
    }

    @Override
    @Transactional
    public int chiudiCampagneScadute(Instant ora, Instant preparatePrima) {
        int eliminate = jdbc.sql("""
                delete from comunicazioni_aperture_campagne
                 where campagna_id in (select campagna_id from comunicazioni_aperture_campagne
                                        where invii = 0 and creata_il <= :limite
                                        order by campagna_id
                                          for update)
                """)
                .param("limite", istante(preparatePrima), Types.TIMESTAMP_WITH_TIMEZONE)
                .update();
        int chiuse = jdbc.sql("""
                update comunicazioni_aperture_campagne set codice = null
                 where campagna_id in (select campagna_id from comunicazioni_aperture_campagne
                                        where codice is not null and scade_il <= :ora
                                        order by campagna_id
                                          for update)
                """)
                .param("ora", istante(ora), Types.TIMESTAMP_WITH_TIMEZONE)
                .update();
        return eliminate + chiuse;
    }

    @Override
    @Transactional
    public int eliminaCampagnePrima(LocalDate mese) {
        return jdbc.sql("delete from comunicazioni_aperture_campagne where mese < :mese")
                .param("mese", mese)
                .update();
    }

    @Override
    @Transactional(readOnly = true)
    public List<ConteggiAperture> conteggi(int soglia) {
        return jdbc.sql("""
                select mese, genere,
                       coalesce(sum(invii) filter (where invii >= :soglia), 0) as invii,
                       coalesce(sum(aperture) filter (where invii >= :soglia), 0) as aperture,
                       bool_or(invii >= :soglia) as sufficienti
                  from comunicazioni_aperture_campagne
                 where invii > 0
                 group by mese, genere
                 order by mese desc, genere
                """)
                .param("soglia", soglia)
                .query((riga, numero) -> new ConteggiAperture(
                        new GruppoAperture(riga.getObject("mese", LocalDate.class),
                                GenereComunicazione.valueOf(riga.getString("genere"))),
                        riga.getInt("invii"), riga.getInt("aperture"), riga.getBoolean("sufficienti")))
                .list();
    }

    /** Il driver di PostgreSQL legge e scrive gli istanti come {@link OffsetDateTime}. */
    private static OffsetDateTime istante(Instant istante) {
        return istante == null ? null : istante.atOffset(ZoneOffset.UTC);
    }

    private static Instant istante(OffsetDateTime istante) {
        return istante == null ? null : istante.toInstant();
    }
}
