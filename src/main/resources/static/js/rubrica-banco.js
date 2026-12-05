import { leggiTutteLePagine } from './elenco-paginato.js';

/**
 * Legge tutta la rubrica di un ruolo, una pagina dopo l'altra: chi la usa risolve i nomi degli account, che possono
 * stare in qualsiasi pagina.
 *
 * @param {'OPT' | 'OPERATORE'} ruolo ruolo degli account
 * @param {(url: string) => Promise<any>} [leggi] funzione che legge una pagina
 * @returns {Promise<Array<{ id: string, nome: string, riferimento: string, stato: string }>>} tutte le voci
 */
export function leggiRubrica(ruolo, leggi) {
    return leggiTutteLePagine('/api/utenze/rubrica', { ruolo }, leggi);
}

/**
 * Costruisce la mappa degli account per ruolo (id -> { id, nome, riferimento, stato, omonimo })
 * usando l'elenco aggiornato letto con {@link leggiRubrica} quando disponibile e non vuoto,
 * oppure ripiegando sulle righe della pagina mostrata in #account nella dashboard Banco.
 */
export function leggiRubricaAccount(ruolo, vociServer = null) {
    const sorgente = Array.isArray(vociServer) && vociServer.length > 0
        ? vociServer
        : Array.from(
            document.querySelectorAll?.(`#account .account-row[data-ruolo="${ruolo}"]`) || [],
            riga => riga.dataset
        );
    const mappa = new Map();
    for (const voce of sorgente) {
        if (!voce?.id) continue;
        const id = String(voce.id);
        mappa.set(id, {
            id,
            nome: String(voce.nome || '').trim(),
            riferimento: String(voce.riferimento || '').trim(),
            stato: String(voce.stato || '').trim()
        });
    }
    const conteggioNomi = new Map();
    for (const account of mappa.values()) {
        const chiaveNome = account.nome.toLocaleLowerCase('it-IT');
        if (chiaveNome) {
            conteggioNomi.set(chiaveNome, (conteggioNomi.get(chiaveNome) || 0) + 1);
        }
    }
    for (const account of mappa.values()) {
        const chiaveNome = account.nome.toLocaleLowerCase('it-IT');
        account.omonimo = chiaveNome ? (conteggioNomi.get(chiaveNome) || 0) > 1 : false;
    }
    return mappa;
}
