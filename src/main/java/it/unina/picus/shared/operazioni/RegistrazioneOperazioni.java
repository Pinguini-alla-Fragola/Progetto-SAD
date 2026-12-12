package it.unina.picus.shared.operazioni;

import jakarta.servlet.Filter;

/**
 * Filtro che annota nel registro delle operazioni i comandi dichiarati con {@link OperazioniTracciate}. Il modulo del
 * registro lo implementa; {@code SecurityConfig} lo inserisce nella catena di Spring Security subito dopo il
 * caricamento della sessione, prima della verifica della sessione, di CSRF e dei permessi: così vede anche le
 * richieste respinte e l'esito dell'accesso. Non importa nulla dai moduli applicativi.
 */
public interface RegistrazioneOperazioni extends Filter {
}
