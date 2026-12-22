package it.unina.picus.utenze.interno.applicazione;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RiferimentiCatalogo;
import it.unina.picus.utenze.interno.dominio.ArchivioAnagraficaOperatori;
import it.unina.picus.utenze.interno.dominio.ArchivioAnagraficaOperatori.AnagraficaOperatore;
import it.unina.picus.utenze.interno.dominio.RegoleAccessoUtenze;

/**
 * Genera in memoria l'anagrafica degli operatori per il Banco, con lo stesso tracciato del modello di importazione,
 * senza conservare copie del file. Contiene dati personali: si legge solo dalla sessione del Banco.
 */
@Service
public class EsportazioneOperatoriService {

    private final ArchivioAnagraficaOperatori operatori;
    private final RiferimentiCatalogo catalogo;

    EsportazioneOperatoriService(ArchivioAnagraficaOperatori operatori, RiferimentiCatalogo catalogo) {
        this.operatori = operatori;
        this.catalogo = catalogo;
    }

    /**
     * Esporta tutti gli operatori attivi o in attesa di attivazione. Se manca un codice ISTAT non consegna un file
     * parziale o non reimportabile.
     *
     * @param attore identità della sessione del Banco
     * @return CSV UTF-8 con BOM
     * @throws IOException se la generazione del file non riesce
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è il Banco
     */
    @Transactional(readOnly = true)
    public byte[] esporta(IdentitaAutenticata attore) throws IOException {
        RegoleAccessoUtenze.verificaBanco(attore);
        List<AnagraficaOperatore> righe = operatori.esportabili();
        Map<String, String> istat = catalogo.codiciIstatComuni(
                righe.stream().map(AnagraficaOperatore::comuneCodice).distinct().toList());
        Map<Long, String> misure = catalogo.codiciMisure(
                righe.stream().map(AnagraficaOperatore::misure).flatMap(Collection::stream).distinct().toList());
        return TracciatoCsvOperatori.TRACCIATO.scrivi(righe.stream()
                .map(riga -> TracciatoCsvOperatori.riga(riga, istat(istat, riga.comuneCodice()), misure)).toList());
    }

    private static String istat(Map<String, String> codici, String comuneCodice) {
        String istat = codici.get(comuneCodice);
        if (istat == null) {
            throw new IllegalStateException("Codice ISTAT non disponibile per l'esportazione degli operatori.");
        }
        return istat;
    }
}
