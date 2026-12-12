/** {@return pagina della comunicazione o del promemoria, la stessa per il Banco e per chi l'ha ricevuta} */
export function indirizzoComunicazione(id) {
    return `/comunicazioni/${encodeURIComponent(id)}`;
}
