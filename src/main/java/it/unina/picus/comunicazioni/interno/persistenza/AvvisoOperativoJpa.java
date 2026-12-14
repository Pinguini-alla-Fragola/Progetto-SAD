package it.unina.picus.comunicazioni.interno.persistenza;

import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi.DestinatarioMisura;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.AvvisoOperativo;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.AzioneNotificata;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.EsitoAzioneNotificata;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.Notifica;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAnnullamenti.AvvisoAnnullamento;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Avviso persistente destinato a un singolo account. La stessa riga è letta come avviso operativo, come notifica del
 * centro notifiche e come avviso di annullamento.
 */
@Entity
@Table(name = "comunicazioni_avvisi_operativi")
class AvvisoOperativoJpa {
    @Id
    private UUID id;
    private UUID richiestaId;
    private UUID contattoId;
    private UUID comunicazioneId;
    private UUID destinatarioId;
    private String tipo;
    private Instant registratoIl;
    private String nomeMisura;
    private String comuneCodice;
    private Instant lettaIl;
    // Trimestre delle schede complete (V54).
    private Short anno;
    private Short trimestre;
    // Riferimenti della richiesta annullata (V68), letti dall'elenco degli annullamenti.
    @Enumerated(EnumType.STRING)
    private DestinatarioMisura tipoDestinatario;
    private Instant inviataIl;
    private UUID titolareId;
    private Instant appuntamentoIl;
    // Azione preparata da un assistente (V94).
    private UUID azioneId;
    private String azioneTipo;
    private String azioneEtichetta;
    private Boolean azioneCompleta;
    private String azioneRiepilogo;
    private String azioneAssistente;
    private Instant azioneScadeIl;
    @Enumerated(EnumType.STRING)
    private EsitoAzioneNotificata azioneEsito;

    protected AvvisoOperativoJpa() {}

    AvvisoOperativo aDto() {
        return new AvvisoOperativo(id, TipoAvviso.valueOf(tipo), richiestaId, contattoId, registratoIl,
                nomeMisura, comuneCodice);
    }

    Notifica aNotifica() {
        TipoAvviso tipoAvviso = TipoAvviso.valueOf(tipo);
        return new Notifica(id, tipoAvviso, tipoAvviso.categoria().orElseThrow(), registratoIl, lettaIl, richiestaId,
                contattoId, comunicazioneId, intero(anno), intero(trimestre), nomeMisura, comuneCodice, azione());
    }

    private AzioneNotificata azione() {
        return azioneId == null ? null : new AzioneNotificata(azioneId, azioneTipo, azioneEtichetta, azioneRiepilogo,
                azioneAssistente, azioneScadeIl, azioneEsito, Boolean.TRUE.equals(azioneCompleta));
    }

    private static Integer intero(Short valore) {
        return valore == null ? null : valore.intValue();
    }

    AvvisoAnnullamento aAnnullamento() {
        return new AvvisoAnnullamento(id, richiestaId, nomeMisura, comuneCodice, tipoDestinatario, inviataIl,
                appuntamentoIl, registratoIl, lettaIl);
    }
}
