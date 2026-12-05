import { initInserimentoConteggi } from './conteggi-opt-inserimento.js';
import { initConsultazioneConteggi } from './conteggi-opt-consultazione.js';

export { valoreConteggio } from './conteggi-opt-inserimento.js';
export { aggiungiFinePeriodo } from './conteggi-opt-consultazione.js';

/**
 * Conteggi trimestrali delle OPT: la OPT li inserisce e consulta i propri, il Banco consulta quelli di tutte.
 *
 * @param {'opt' | 'banco'} area area della dashboard
 */
export async function initConteggiOpt(area) {
    if (area === 'opt') return initInserimentoConteggi();
    if (area === 'banco') return initConsultazioneConteggi();
    return undefined;
}
