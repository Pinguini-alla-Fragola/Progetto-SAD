/**
 * Profilo dell'operatore: nome e cognome, che il Banco vede nelle schede e nel menu dell'account. L'email resta in
 * sola lettura: la cambia il Banco.
 */
import { api } from './area-client.js';
import { mostraErroriForm, mostraEsito, pulisciErroriForm } from './esiti-form.js';

const URL_PROFILO = '/api/operatore/profilo';
const CAMPI = { nome: 'Indica il tuo nome', cognome: 'Indica il tuo cognome' };

/**
 * Iniziali del nome come nel menu dell'account: prima lettera o cifra della prima e dell'ultima parola.
 * @param {string} nome
 */
export function iniziali(nome) {
    const lettere = nome.split(/\s+/)
        .map(parola => parola.match(/[\p{L}\p{N}]/u)?.[0])
        .filter(Boolean);
    if (!lettere.length) return '?';
    return (lettere[0] + (lettere.length > 1 ? lettere.at(-1) : '')).toLocaleUpperCase('it');
}

/**
 * Durante il salvataggio nome e cognome si leggono ma non si modificano, così la risposta non cancella quello che si
 * scrive nel frattempo; dopo un errore restano i dati inseriti, per riprovare.
 */
function blocca(modulo, campi, bloccati) {
    for (const campo of campi) campo.readOnly = bloccati;
    modulo.setAttribute('aria-busy', String(bloccati));
}

/** Il nuovo nome nel menu dell'account, senza ricaricare la pagina. */
function aggiornaTestata(doc, nome) {
    for (const testo of doc.querySelectorAll('.menu-account-chi strong')) testo.textContent = nome;
    for (const pulsante of doc.querySelectorAll('.testata-azioni > .account-cerchio')) {
        pulsante.setAttribute('aria-label', `Menu dell’account ${nome}`);
    }
    for (const cerchio of doc.querySelectorAll('.account-cerchio > span[aria-hidden="true"]')) {
        cerchio.textContent = iniziali(nome);
    }
}

/**
 * @param {Document} [doc]
 * @param {{api?: typeof api}} [dipendenze] sostituibili nei test
 */
export function collegaProfiloOperatore(doc = document, { api: chiamata = api } = {}) {
    const modulo = doc.getElementById('modulo-profilo-operatore');
    if (!modulo) return;
    const esito = modulo.querySelector('.form-submit .picus-esito');
    const invio = modulo.querySelector('button[type="submit"]');
    const campo = nome => modulo.elements.namedItem(nome);

    modulo.addEventListener('submit', async evento => {
        evento.preventDefault();
        if (invio.disabled) return;
        pulisciErroriForm(modulo);
        const valori = Object.fromEntries(Object.keys(CAMPI).map(nome => [nome, campo(nome).value.trim()]));
        const mancanti = Object.fromEntries(Object.entries(CAMPI).filter(([nome]) => !valori[nome]));
        if (Object.keys(mancanti).length) {
            mostraEsito(esito, '');
            mostraErroriForm(modulo, mancanti);
            return;
        }
        const campi = Object.keys(CAMPI).map(campo);
        invio.disabled = true;
        blocca(modulo, campi, true);
        mostraEsito(esito, 'Salvataggio…');
        try {
            const salvato = await chiamata(URL_PROFILO, { method: 'PUT', body: valori });
            for (const nome of Object.keys(CAMPI)) campo(nome).value = salvato?.[nome] ?? valori[nome];
            aggiornaTestata(doc, `${campo('nome').value} ${campo('cognome').value}`);
            mostraEsito(esito, 'Profilo salvato.');
        } catch (causa) {
            if (Object.keys(causa?.campi ?? {}).some(nome => nome in CAMPI)) {
                mostraEsito(esito, '');
                mostraErroriForm(modulo, causa.campi);
            } else {
                mostraEsito(esito, causa?.message || 'Impossibile salvare il profilo. Riprova.',
                    { errore: true, mostraLogin: causa?.stato === 401 });
            }
        } finally {
            blocca(modulo, campi, false);
            invio.disabled = false;
        }
    });
}
