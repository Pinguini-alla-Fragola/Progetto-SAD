package it.unina.picus.utenze.api;

import it.unina.picus.utenze.api.UtenzeApi.AccountAmministrativo;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;
import java.util.UUID;

/** Consultazione del profilo OPT e gestione della continuità delle utenze. */
public interface GestioneProfiliApi {
    ProfiloOpt profiloOpt(IdentitaAutenticata attore);
    ProfiloOpt aggiornaReferente(IdentitaAutenticata attore, String referente);
    AccountAmministrativo modificaEmail(IdentitaAutenticata attore, UUID id, String email);
    AccountAmministrativo riattiva(IdentitaAutenticata attore, UUID id, RuoloUtente ruolo);

    record ProfiloOpt(String codiceStruttura, String codiceFiscale, String comuneCodice, String email,
                     String referente) {}
}
