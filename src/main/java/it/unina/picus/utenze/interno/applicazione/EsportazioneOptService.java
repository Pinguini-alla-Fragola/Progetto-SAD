package it.unina.picus.utenze.interno.applicazione;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RiferimentiCatalogo;
import it.unina.picus.utenze.interno.applicazione.ArchivioAnagraficaOpt.AnagraficaCsv;
import it.unina.picus.utenze.interno.dominio.RegoleAccessoUtenze;

/** Genera l'anagrafica corrente del Banco direttamente in memoria, senza conservare copie del file. */
@Service
public class EsportazioneOptService {

    private static final CSVFormat FORMATO = CSVFormat.RFC4180.builder().setDelimiter(';').get();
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
     * @return CSV UTF-8 con la stessa intestazione richiesta dal lettore
     * @throws IOException se la generazione del file non riesce
     */
    @Transactional(readOnly = true)
    public byte[] esporta(IdentitaAutenticata attore) throws IOException {
        RegoleAccessoUtenze.verificaBanco(attore);
        var righe = profili.anagraficheEsportabili();
        var codici = catalogo.codiciIstatComuni(righe.stream().map(AnagraficaCsv::comuneCodice).distinct().toList());
        var file = new ByteArrayOutputStream();
        try (var csv = new CSVPrinter(new OutputStreamWriter(file, StandardCharsets.UTF_8), FORMATO)) {
            csv.printRecord(LettoreCsvOpt.COLONNE_OBBLIGATORIE);
            for (var riga : righe) {
                String istat = codici.get(riga.comuneCodice());
                if (istat == null) {
                    throw new IllegalStateException("Codice ISTAT non disponibile per l'esportazione delle OPT.");
                }
                csv.printRecord(CellaCsvOpt.scrivi(riga.codiceStruttura()), CellaCsvOpt.scrivi(riga.nome()),
                        istat, CellaCsvOpt.scrivi(riga.email()));
            }
        }
        return file.toByteArray();
    }
}
