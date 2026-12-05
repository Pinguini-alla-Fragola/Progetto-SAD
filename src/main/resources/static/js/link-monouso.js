/**
 * Token dei link monouso di attivazione e di recupero della password.
 *
 * Il link porta il token nel frammento (`#token=...`), che il browser non invia al server: non finisce nei log
 * di accesso né nell'header Referer. I link spediti prima di questo cambio lo portano ancora nella query string
 * (`?token=...`) e si leggono finché non scadono: al più 72 ore, la validità del link di attivazione. Poi la
 * lettura della query string si può togliere.
 *
 * Letto il token, l'indirizzo viene ripulito subito, così non resta nella cronologia né nella barra degli indirizzi.
 */
export function leggiTokenDelLink(posizione = location, cronologia = history) {
    const dalFrammento = new URLSearchParams(posizione.hash.slice(1)).get('token');
    const token = dalFrammento ?? new URLSearchParams(posizione.search).get('token');
    if (posizione.hash || posizione.search) {
        cronologia.replaceState(null, '', posizione.pathname);
    }
    return token && token.trim() ? token : null;
}
