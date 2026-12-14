import { leggiTutteLePagine } from './elenco-paginato.js';

/**
 * Legge tutta la rubrica di un ruolo, una pagina dopo l'altra: chi la usa risolve i nomi degli account, che possono
 * stare in qualsiasi pagina.
 *
 * @param {'OPT' | 'OPERATORE'} ruolo ruolo degli account
 * @param {(url: string) => Promise<any>} [leggi] funzione che legge una pagina
 * @returns {Promise<Array<{ id: string, nome: string, riferimento: string, stato: string, omonimo: boolean }>>}
 *     tutte le voci
 */
export function leggiRubrica(ruolo, leggi) {
    return leggiTutteLePagine('/api/utenze/rubrica', { ruolo }, leggi);
}

/**
 * Voci della rubrica per identificativo, con i campi che le scelte mostrano. {@code omonimo} arriva dal server, che
 * confronta il nome con tutti gli account del ruolo e non solo con quelli di una pagina.
 *
 * @param {Array<{ id: string, nome?: string, riferimento?: string, stato?: string, omonimo?: boolean }>} voci voci
 *     lette con {@link leggiRubrica}
 * @returns {Map<string, { id: string, nome: string, riferimento: string, stato: string, omonimo: boolean }>}
 */
export function rubricaPerId(voci) {
    const mappa = new Map();
    for (const voce of voci) {
        if (!voce?.id) continue;
        const id = String(voce.id);
        mappa.set(id, {
            id,
            nome: String(voce.nome || '').trim(),
            riferimento: String(voce.riferimento || '').trim(),
            stato: String(voce.stato || '').trim(),
            omonimo: voce.omonimo === true
        });
    }
    return mappa;
}
