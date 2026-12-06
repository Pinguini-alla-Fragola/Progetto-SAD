package it.unina.picus.registro.interno.applicazione;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.registro.interno.applicazione.ArchivioRegistro.VoceArchiviata;
import it.unina.picus.registro.interno.dominio.FiltroRegistro;
import it.unina.picus.registro.interno.dominio.PeriodoDiConservazione;
import it.unina.picus.registro.interno.dominio.VoceRegistro;
import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.NomiAccountApi;
import it.unina.picus.utenze.api.RuoloUtente;

/** Scrive il registro e lo mostra al Banco, con i nomi degli account letti in blocco per ogni pagina. */
@Service
class ServizioRegistroOperazioni implements RegistroOperazioni, ConsultazioneRegistro {

    private final ArchivioRegistro archivio;
    private final NomiAccountApi nomi;
    private final PeriodoDiConservazione conservazione;

    ServizioRegistroOperazioni(ArchivioRegistro archivio, NomiAccountApi nomi, PeriodoDiConservazione conservazione) {
        this.archivio = archivio;
        this.nomi = nomi;
        this.conservazione = conservazione;
    }

    /**
     * Fuori da ogni transazione di chi chiama: la voce resta anche se l'operazione annullasse la propria, e una sola
     * istruzione in autocommit costa un solo giro verso il database.
     */
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void registra(VoceRegistro voce) {
        archivio.aggiungi(voce);
    }

    @Override
    @Transactional(readOnly = true)
    public Pagina<VoceConsultata> consulta(IdentitaAutenticata attore, FiltroRegistro filtro, Paginazione pagina) {
        ControlloAccesso.richiedi(attore != null && attore.ruolo() == RuoloUtente.BANCO,
                "Registro delle operazioni riservato al Banco");
        if (filtro.impossibile()) {
            return Pagina.vuota(pagina);
        }
        return Pagina.letta(archivio.cerca(filtro, pagina), pagina, () -> archivio.conta(filtro))
                .mapElenco(this::conNomi);
    }

    @Override
    public int mesiDiConservazione() {
        return conservazione.mesi();
    }

    private List<VoceConsultata> conNomi(List<VoceArchiviata> voci) {
        Set<UUID> account = voci.stream().map(archiviata -> archiviata.voce().accountId())
                .filter(Objects::nonNull)
                .collect(Collectors.toUnmodifiableSet());
        Map<UUID, String> nomiAccount = account.isEmpty() ? Map.of() : nomi.nomiVisualizzati(account);
        return voci.stream().map(archiviata -> consultata(archiviata, nomiAccount)).toList();
    }

    private static VoceConsultata consultata(VoceArchiviata archiviata, Map<UUID, String> nomiAccount) {
        VoceRegistro voce = archiviata.voce();
        String nome = voce.accountId() == null ? null : nomiAccount.get(voce.accountId());
        return new VoceConsultata(archiviata.id(), voce.istante(), voce.operazione(), voce.esito(), voce.accountId(),
                nome, voce.ruolo(), voce.indirizzoIp(), voce.risorsa());
    }
}
