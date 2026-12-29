package it.unina.picus.utenze.interno.applicazione;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RiferimentiCatalogo;
import it.unina.picus.utenze.interno.dominio.ArchivioAnagraficaOpt;
import it.unina.picus.utenze.interno.dominio.ArchivioAnagraficaOpt.AnagraficaCsv;
import it.unina.picus.utenze.interno.dominio.RegoleAccessoUtenze;

/** Genera l'anagrafica corrente del Banco direttamente in memoria, senza conservare copie del file. */
@Service
public class EsportazioneOptService {

    private final ArchivioAnagraficaOpt profili;
    private final RiferimentiCatalogo catalogo;

    EsportazioneOptService(ArchivioAnagraficaOpt profili, RiferimentiCatalogo catalogo) {
        this.profili = profili;
        this.catalogo = catalogo;
    }

    /**
     * Esporta tutte le OPT attive o in attesa, comprese quelle registrate a mano.
     * Se manca un codice ISTAT non consegna un file parziale o non reimportabile.
     *
     * @param attore identità della sessione del Banco
     * @return CSV UTF-8 con BOM, con lo stesso tracciato del modello di importazione
     * @throws IOException se la generazione del file non riesce
     */
    @Transactional(readOnly = true)
    public byte[] esporta(IdentitaAutenticata attore) throws IOException {
        RegoleAccessoUtenze.verificaBanco(attore);
        var righe = profili.anagraficheEsportabili();
        var codici = catalogo.codiciIstatComuni(righe.stream().map(AnagraficaCsv::comuneCodice).distinct().toList());
        var csv = righe.stream().map(riga -> List.of(riga.codiceStruttura(), riga.nome(),
                istat(codici, riga.comuneCodice()), riga.email())).toList();
        return LettoreCsvOpt.TRACCIATO.scrivi(csv);
    }

    private static String istat(Map<String, String> codici, String comuneCodice) {
        String istat = codici.get(comuneCodice);
        if (istat == null) {
            throw new IllegalStateException("Codice ISTAT non disponibile per l'esportazione delle OPT.");
        }
        return istat;
    }
}
