package it.unina.picus.comunicazioni.interno.persistenza;

import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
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
 * Misurazione delle aperture su PostgreSQL, con SQL esplicito. Invio e caricamento aggiornano prima la riga dell'invio
 * e poi quella del gruppo, sempre in quest'ordine: due richieste concorrenti dello stesso invio si mettono in fila
 * sulla riga dell'invio e solo la prima trova il caricamento ancora da registrare.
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
                        riga.getLong("versione_record"), istante(riga.getObject("aggiornata_il", OffsetDateTime.class))))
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
    public void preparaInvio(UUID invioId, UUID destinatarioId, GenereComunicazione genere, String impronta,
            Instant istante) {
        jdbc.sql("""
                insert into comunicazioni_aperture_invii (invio_id, destinatario_id, genere, creato_il)
                values (:invio, :destinatario, :genere, :istante)
                on conflict (invio_id) do nothing
                """)
                .param("invio", invioId)
                .param("destinatario", destinatarioId)
                .param("genere", genere.name())
                .param("istante", istante(istante), Types.TIMESTAMP_WITH_TIMEZONE)
                .update();
        jdbc.sql("insert into comunicazioni_aperture_token (impronta, invio_id) values (:impronta, :invio)")
                .param("impronta", impronta)
                .param("invio", invioId)
                .update();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<InvioRiuscito> segnaRiuscito(UUID invioId, Instant istante, LocalDate mese, Instant scadeIl) {
        return jdbc.sql("""
                update comunicazioni_aperture_invii
                   set inviato_il = :istante, mese = :mese, scade_il = :scade
                 where invio_id = :invio and inviato_il is null
                returning destinatario_id, genere, caricato_il is not null as caricato
                """)
                .param("istante", istante(istante), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("mese", mese)
                .param("scade", istante(scadeIl), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("invio", invioId)
                .query((riga, numero) -> new InvioRiuscito(riga.getObject("destinatario_id", UUID.class),
                        GenereComunicazione.valueOf(riga.getString("genere")), riga.getBoolean("caricato")))
                .optional();
    }

    /** L'inserimento con {@code on conflict do update} blocca la riga del gruppo, anche quando la crea. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean contaInvio(GruppoAperture gruppo, boolean aperto) {
        return jdbc.sql("""
                insert into comunicazioni_aperture_mensili as m (mese, genere, invii, aperture)
                values (:mese, :genere, 1, :aperture)
                on conflict (mese, genere) do update
                   set invii = m.invii + 1, aperture = m.aperture + excluded.aperture
                returning m.destinatari_sufficienti
                """)
                .param("mese", gruppo.mese())
                .param("genere", gruppo.genere().name())
                .param("aperture", aperto ? 1 : 0)
                .query(Boolean.class)
                .single();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int aggiungiDestinatario(GruppoAperture gruppo, String chiave) {
        jdbc.sql("""
                insert into comunicazioni_aperture_destinatari (mese, genere, chiave)
                values (:mese, :genere, :chiave)
                on conflict do nothing
                """)
                .param("mese", gruppo.mese())
                .param("genere", gruppo.genere().name())
                .param("chiave", chiave)
                .update();
        return jdbc.sql("""
                select count(*) from comunicazioni_aperture_destinatari where mese = :mese and genere = :genere
                """)
                .param("mese", gruppo.mese())
                .param("genere", gruppo.genere().name())
                .query(Integer.class)
                .single();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void segnaSufficiente(GruppoAperture gruppo) {
        jdbc.sql("""
                update comunicazioni_aperture_mensili set destinatari_sufficienti = true
                 where mese = :mese and genere = :genere
                """)
                .param("mese", gruppo.mese())
                .param("genere", gruppo.genere().name())
                .update();
        jdbc.sql("delete from comunicazioni_aperture_destinatari where mese = :mese and genere = :genere")
                .param("mese", gruppo.mese())
                .param("genere", gruppo.genere().name())
                .update();
    }

    /**
     * Una sola istruzione trova l'invio dal codice e registra il caricamento: in {@code read committed} una richiesta
     * concorrente aspetta la riga e, rilette le condizioni, non trova più il caricamento da registrare.
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<GruppoAperture> registraCaricamento(String impronta, Instant istante) {
        List<Optional<GruppoAperture>> righe = jdbc.sql("""
                update comunicazioni_aperture_invii i
                   set caricato_il = :istante
                  from comunicazioni_aperture_token t
                 where t.impronta = :impronta and i.invio_id = t.invio_id and i.caricato_il is null
                   and (i.scade_il is null or :istante < i.scade_il)
                returning i.mese, i.genere
                """)
                .param("istante", istante(istante), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("impronta", impronta)
                .query((riga, numero) -> {
                    LocalDate mese = riga.getObject("mese", LocalDate.class);
                    return mese == null ? Optional.<GruppoAperture>empty()
                            : Optional.of(new GruppoAperture(mese,
                                    GenereComunicazione.valueOf(riga.getString("genere"))));
                })
                .list();
        return righe.stream().flatMap(Optional::stream).findFirst();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void contaApertura(GruppoAperture gruppo) {
        jdbc.sql("""
                update comunicazioni_aperture_mensili set aperture = aperture + 1
                 where mese = :mese and genere = :genere
                """)
                .param("mese", gruppo.mese())
                .param("genere", gruppo.genere().name())
                .update();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int eliminaInviiDi(UUID destinatarioId) {
        return jdbc.sql("delete from comunicazioni_aperture_invii where destinatario_id = :destinatario")
                .param("destinatario", destinatarioId)
                .update();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int eliminaTuttiGliInvii() {
        return jdbc.sql("delete from comunicazioni_aperture_invii").update();
    }

    @Override
    @Transactional
    public int eliminaInviiScaduti(Instant ora, Instant preparatiPrima) {
        return jdbc.sql("""
                delete from comunicazioni_aperture_invii
                 where scade_il <= :ora or (inviato_il is null and creato_il <= :limite)
                """)
                .param("ora", istante(ora), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("limite", istante(preparatiPrima), Types.TIMESTAMP_WITH_TIMEZONE)
                .update();
    }

    @Override
    @Transactional
    public int eliminaChiaviPrima(LocalDate mese) {
        return jdbc.sql("delete from comunicazioni_aperture_destinatari where mese < :mese")
                .param("mese", mese)
                .update();
    }

    @Override
    @Transactional
    public int eliminaConteggiPrima(LocalDate mese) {
        return jdbc.sql("delete from comunicazioni_aperture_mensili where mese < :mese")
                .param("mese", mese)
                .update();
    }

    @Override
    @Transactional(readOnly = true)
    public List<ConteggiAperture> conteggi() {
        return jdbc.sql("""
                select mese, genere, invii, aperture, destinatari_sufficienti
                  from comunicazioni_aperture_mensili
                 order by mese desc, genere
                """)
                .query((riga, numero) -> new ConteggiAperture(
                        new GruppoAperture(riga.getObject("mese", LocalDate.class),
                                GenereComunicazione.valueOf(riga.getString("genere"))),
                        riga.getInt("invii"), riga.getInt("aperture"), riga.getBoolean("destinatari_sufficienti")))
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
