/**
 * Token dei link monouso di attivazione e di recupero della password.
 *
 * Il link porta il token nel frammento (`#token=...`), che il browser non invia al server: non finisce nei log
 * di accesso né nell'header Referer. Un token nella query string non vale.
 *
 * L'indirizzo viene ripulito subito, frammento e query string, così il token non resta nella cronologia né nella
 * barra degli indirizzi.
 */
export function leggiTokenDelLink(posizione = location, cronologia = history) {
    const token = new URLSearchParams(posizione.hash.slice(1)).get('token');
    if (posizione.hash || posizione.search) {
        cronologia.replaceState(null, '', posizione.pathname);
    }
    return token && token.trim() ? token : null;
}
