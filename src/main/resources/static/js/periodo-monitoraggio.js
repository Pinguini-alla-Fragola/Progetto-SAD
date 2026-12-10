import { api } from './area-client.js';

/** Periodi del monitoraggio scelti dal server: anni con schede, primo trimestre e ultimo concluso. */
export const PERIODI = '/api/monitoraggio/trimestri';

/**
 * Un trimestre come lo scrive il server (`{anno, numero}`) nella forma delle pagine (`{anno, trimestre}`).
 *
 * @param {{anno: number, numero: number}} trimestre trimestre letto dal server
 * @returns {{anno: number, trimestre: number}}
 */
export const daServer = ({ anno, numero }) => ({ anno, trimestre: numero });

/**
 * Legge i periodi del monitoraggio: l'ultimo trimestre concluso è quello del calendario di Roma sull'orologio del
 * server, non del dispositivo.
 *
 * @returns {Promise<{anni: number[], primo: {anno: number, trimestre: number}, ultimo: {anno: number, trimestre: number}}>}
 */
export async function leggiPeriodi() {
    const { anni, primo, ultimoConcluso } = await api(PERIODI);
    return { anni: anni ?? [], primo: daServer(primo), ultimo: daServer(ultimoConcluso) };
}
