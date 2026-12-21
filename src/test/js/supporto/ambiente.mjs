/**
 * Supporto comune ai test dei moduli dell'interfaccia: globali del browser sostituiti per un solo test,
 * attese che lasciano girare promesse e timer, risposte del server controllate dal test.
 */
import assert from 'node:assert/strict';

/**
 * Sostituisce un globale (document, window, fetch, sessionStorage...) per la durata del test e ripristina
 * quello di prima alla fine, anche se il test fallisce.
 *
 * @param {import('node:test').TestContext} t contesto del test
 * @param {string} nome nome del globale
 * @param {*} valore valore da usare durante il test
 * @returns {*} il valore installato
 */
export function sostituisciGlobale(t, nome, valore) {
    // Si ricorda solo il valore di prima della prima sostituzione nel test: t.after gira in ordine di
    // registrazione, quindi ripristinare ogni sostituzione lascerebbe installato il primo finto.
    const originali = originaliPerTest.get(t) ?? new Map();
    if (!originaliPerTest.has(t)) {
        originaliPerTest.set(t, originali);
        t.after(() => {
            for (const [nome, precedente] of originali) {
                if (precedente) Object.defineProperty(globalThis, nome, precedente);
                else delete globalThis[nome];
            }
            originaliPerTest.delete(t);
        });
    }
    if (!originali.has(nome)) originali.set(nome, Object.getOwnPropertyDescriptor(globalThis, nome));
    Object.defineProperty(globalThis, nome, { value: valore, configurable: true, writable: true });
    return valore;
}

const originaliPerTest = new WeakMap();

/** Come {@link sostituisciGlobale} per più globali insieme: {@code sostituisciGlobali(t, { document, window })}. */
export function sostituisciGlobali(t, globali) {
    for (const [nome, valore] of Object.entries(globali)) sostituisciGlobale(t, nome, valore);
}

/** Un giro del ciclo degli eventi: si completano le promesse già risolte e le risposte finte già pronte. */
export const prossimoGiro = () => new Promise(resolve => setImmediate(resolve));

/** Lascia passare {@code giri} giri del ciclo degli eventi, senza attese a tempo. */
export async function attendiGiri(giri = 10) {
    for (let i = 0; i < giri; i++) await prossimoGiro();
}

/**
 * Attende che la condizione diventi vera girando il ciclo degli eventi, senza tempo reale; fallisce con
 * la descrizione se dopo {@code giri} giri non lo è ancora.
 */
export async function attendiChe(condizione, descrizione = 'condizione attesa', giri = 500) {
    for (let giro = 0; giro < giri; giro++) {
        let vera = false;
        try { vera = Boolean(condizione()); } catch { vera = false; }
        if (vera) return;
        await prossimoGiro();
    }
    assert.fail('condizione non raggiunta: ' + descrizione);
}

/** Una risposta del server che il test consegna quando vuole: utile per provare letture lente o fuori ordine. */
export function rispostaInSospeso() {
    let consegna;
    const risposta = new Promise(risolvi => { consegna = risolvi; });
    return { risposta, consegna };
}

/**
 * Iscrizione agli aggiornamenti che fa subito la prima lettura, come con il flusso già attivo.
 *
 * @param {(argomenti: string | string[], aggiorna: Function, opzioni: object) => unknown} [registra] vede ogni iscrizione
 */
export const seguiSubito = (registra = () => {}) => (argomenti, aggiorna, opzioni = {}) => {
    registra(argomenti, aggiorna, opzioni);
    const { primaLettura } = opzioni;
    if (primaLettura) void (primaLettura === true ? aggiorna : primaLettura)({});
    return () => {};
};
