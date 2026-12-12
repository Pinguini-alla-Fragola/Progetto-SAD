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
 * Misurazione delle aperture su PostgreSQL, con SQL esplicito. Chi tocca più righe le blocca sempre nello stesso
 * ordine: codice, voce di coda, invio, gruppo. Invio riuscito e caricamento partono dalla riga del codice; revoca,
 * spegnimento e pulizia eliminano prima i codici e poi gli invii. Due richieste concorrenti dello stesso codice si
 * mettono in fila sulla sua riga e solo la prima trova il caricamento ancora da registrare.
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
    public boolean invioGiaContato(UUID invioId) {
        return jdbc.sql("select invio_contato from comunicazioni_avvisi_email where invio_id = :invio")
                .param("invio", invioId)
                .query(Boolean.class)
                .optional()
                .orElse(false);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean segnaPassaggio(String impronta, Instant istante) {
        return jdbc.sql("update comunicazioni_aperture_token set passaggio_il = :istante where impronta = :impronta")
                .param("istante", istante(istante), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("impronta", impronta)
                .update() == 1;
    }

    /**
     * Un invio senza voce di coda, che nella consegna non capita, si conta lo stesso: la voce serve solo a ricordare
     * l'invio contato dopo una revoca.
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<InvioRiuscito> segnaRiuscito(UUID invioId, String impronta, Instant inviatoIl, LocalDate mese,
            Instant scadeIl) {
        List<Optional<Instant>> codice = jdbc.sql("""
                select caricato_il from comunicazioni_aperture_token
                 where impronta = :impronta and invio_id = :invio
                   for update
                """)
                .param("impronta", impronta)
                .param("invio", invioId)
                .query((riga, numero) -> Optional.ofNullable(istante(riga.getObject("caricato_il",
                        OffsetDateTime.class))))
                .list();
        if (codice.isEmpty() || giaContato(invioId)) {
            return Optional.empty();
        }
        Instant caricatoIl = codice.getFirst()
                .filter(caricato -> !caricato.isBefore(inviatoIl) && caricato.isBefore(scadeIl))
                .orElse(null);
        Optional<InvioRiuscito> riuscito = jdbc.sql("""
                update comunicazioni_aperture_invii
                   set inviato_il = :inviato, mese = :mese, scade_il = :scade, impronta_riuscita = :impronta,
                       caricato_il = :caricato
                 where invio_id = :invio and inviato_il is null
                returning destinatario_id, genere, caricato_il is not null as caricato
                """)
                .param("inviato", istante(inviatoIl), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("mese", mese)
                .param("scade", istante(scadeIl), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("impronta", impronta)
                .param("caricato", istante(caricatoIl), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("invio", invioId)
                .query((riga, numero) -> new InvioRiuscito(riga.getObject("destinatario_id", UUID.class),
                        GenereComunicazione.valueOf(riga.getString("genere")), riga.getBoolean("caricato")))
                .optional();
        if (riuscito.isPresent()) {
            jdbc.sql("update comunicazioni_avvisi_email set invio_contato = true where invio_id = :invio")
                    .param("invio", invioId)
                    .update();
            jdbc.sql("delete from comunicazioni_aperture_token where invio_id = :invio and impronta <> :impronta")
                    .param("invio", invioId)
                    .param("impronta", impronta)
                    .update();
        }
        return riuscito;
    }

    /** Legge e blocca la voce di coda dell'invio: vero se l'invio è già contato. */
    private boolean giaContato(UUID invioId) {
        return jdbc.sql("select invio_contato from comunicazioni_avvisi_email where invio_id = :invio for update")
                .param("invio", invioId)
                .query(Boolean.class)
                .optional()
                .orElse(false);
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
     * La prima istruzione blocca la riga del codice e ne registra la prima richiesta dal passaggio al server di posta:
     * in {@code read committed} una richiesta concorrente dello stesso codice aspetta e poi non la trova più da
     * registrare. La seconda conta l'apertura solo per il codice del tentativo riuscito, dentro la finestra.
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<GruppoAperture> registraCaricamento(String impronta, Instant istante) {
        Optional<UUID> invio = jdbc.sql("""
                update comunicazioni_aperture_token set caricato_il = :istante
                 where impronta = :impronta and caricato_il is null and passaggio_il <= :istante
                returning invio_id
                """)
                .param("istante", istante(istante), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("impronta", impronta)
                .query(UUID.class)
                .optional();
        if (invio.isEmpty()) {
            return Optional.empty();
        }
        return jdbc.sql("""
                update comunicazioni_aperture_invii set caricato_il = :istante
                 where invio_id = :invio and impronta_riuscita = :impronta and caricato_il is null
                   and inviato_il <= :istante and :istante < scade_il
                returning mese, genere
                """)
                .param("istante", istante(istante), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("invio", invio.get())
                .param("impronta", impronta)
                .query((riga, numero) -> new GruppoAperture(riga.getObject("mese", LocalDate.class),
                        GenereComunicazione.valueOf(riga.getString("genere"))))
                .optional();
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
        jdbc.sql("""
                delete from comunicazioni_aperture_token t
                 using comunicazioni_aperture_invii i
                 where t.invio_id = i.invio_id and i.destinatario_id = :destinatario
                """)
                .param("destinatario", destinatarioId)
                .update();
        return jdbc.sql("delete from comunicazioni_aperture_invii where destinatario_id = :destinatario")
                .param("destinatario", destinatarioId)
                .update();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int eliminaTuttiGliInvii() {
        jdbc.sql("delete from comunicazioni_aperture_token").update();
        return jdbc.sql("delete from comunicazioni_aperture_invii").update();
    }

    @Override
    @Transactional
    public int eliminaInviiScaduti(Instant ora, Instant preparatiPrima) {
        jdbc.sql("""
                delete from comunicazioni_aperture_token t
                 using comunicazioni_aperture_invii i
                 where t.invio_id = i.invio_id
                   and (i.scade_il <= :ora or (i.inviato_il is null and i.creato_il <= :limite))
                """)
                .param("ora", istante(ora), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("limite", istante(preparatiPrima), Types.TIMESTAMP_WITH_TIMEZONE)
                .update();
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
