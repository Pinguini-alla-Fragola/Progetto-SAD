package it.unina.picus.registro.interno.applicazione;

import it.unina.picus.registro.interno.dominio.FiltroRegistro;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/** Consultazione del registro delle operazioni, riservata al Banco. */
public interface ConsultazioneRegistro {

    /**
     * Legge una pagina del registro dalla voce più recente, con il nome dell'account di ogni voce.
     *
     * @param attore identità verificata di chi consulta
     * @param filtro criteri di consultazione
     * @param pagina pagina da leggere
     * @return voci della pagina
     * @throws it.unina.picus.shared.AccessoNegatoException se chi consulta non è il Banco
     */
    Pagina<VoceConsultata> consulta(IdentitaAutenticata attore, FiltroRegistro filtro, Paginazione pagina);

    /** @return mesi per cui il registro conserva le voci */
    int mesiDiConservazione();
}
