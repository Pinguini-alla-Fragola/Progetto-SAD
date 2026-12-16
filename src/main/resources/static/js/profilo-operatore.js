/**
 * Profilo dell'operatore: nome e cognome, che il Banco vede nelle schede e nel menu dell'account, e i comuni in cui
 * lavora oltre a quello scelto dal Banco. L'email e il comune del Banco restano in sola lettura: li cambia il Banco.
 */
import { iscrivi, rileggiAModuloFermo } from './aggiornamenti.js';
import { api } from './area-client.js';
import { collegaCampoComune } from './campo-comune.js';
import { el, elSvg } from './dom.js';
import { mostraFatto } from './attesa-pulsante.js';
import { mostraAttesa, mostraErroriForm, mostraEsito, mostraSchedaDelPrimoErrore, pulisciErroriForm } from './esiti-form.js';

const URL_PROFILO = '/api/operatore/profilo';
const CAMPI = { nome: 'Indica il tuo nome', cognome: 'Indica il tuo cognome' };
/** Campo dei comuni di lavoro negli errori del server. */
const CAMPO_COMUNI = 'comuni';
/** Comuni che l'operatore può aggiungere a quello del Banco, come sul server. */
export const MASSIMO_COMUNI = 15;
const AIUTO_COMUNI = `Fino a ${MASSIMO_COMUNI} comuni oltre a quello scelto dal Banco.`;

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

function pillolaComune(codice, nome) {
    const voce = el('li', null, 'comune-lavoro');
    voce.dataset.codice = codice;
    const togli = el('button', null, 'comune-lavoro-togli');
    togli.type = 'button';
    togli.setAttribute('aria-label', 'Togli ' + nome);
    const icona = elSvg('svg', { class: 'icon', 'aria-hidden': 'true' });
    icona.append(elSvg('use', { href: '/img/icons.svg#close' }));
    togli.append(icona);
    voce.append(el('span', nome), togli);
    return voce;
}

/**
 * Comuni di lavoro: una pillola per comune, con «Togli», e un campo con ricerca per aggiungerne. Il comune del Banco
 * è la prima pillola e non si toglie; dall'elenco del campo mancano i comuni già scelti. Le modifiche valgono al
 * salvataggio del profilo. Si confrontano con gli ultimi comuni letti o salvati, senza badare all'ordine: se sono gli
 * stessi il salvataggio non li manda, così non cancella quelli aggiunti nel frattempo da un'altra scheda.
 *
 * @returns {{codici: () => string[], modificati: () => boolean, blocca: (bloccati: boolean) => void,
 *     mostra: (salvati: {codice: string, nome: string}[]) => void, focus: () => void} | null} null se la pagina
 *     non ha la sezione
 */
function collegaComuniLavoro(modulo, esito, collegaComune) {
    const gruppo = modulo.querySelector('[data-comuni]');
    const select = gruppo?.querySelector('select');
    const elenco = modulo.querySelector('.comuni-lavoro');
    if (!select || !elenco) return null;
    const aiuto = gruppo.querySelector('.campo-aiuto');
    const annuncio = modulo.querySelector('[data-annuncio-comuni]');
    const opzioni = [...select.options];
    const vuota = opzioni.find(opzione => !opzione.value);
    const tutte = opzioni.filter(opzione => opzione.value);
    const nomi = new Map(tutte.map(opzione => [opzione.value, opzione.dataset.nome || opzione.textContent]));
    collegaComune(select, { segnaposto: 'Scrivi il comune' });
    const campoTesto = () => select.previousElementSibling?.querySelector?.('input');
    const aggiunti = () => [...elenco.querySelectorAll('.comune-lavoro:not(.comune-lavoro-fisso)')];
    const codici = () => aggiunti().map(voce => voce.dataset.codice);
    const insieme = elenco => [...new Set(elenco)].sort((a, b) => a.localeCompare(b)).join(' ');
    let riferimento = insieme(codici());
    let bloccati = false;
    let esclusi = '';

    const aggiorna = () => {
        const scelti = [...elenco.querySelectorAll('.comune-lavoro')].map(voce => voce.dataset.codice);
        // Le opzioni si rifanno solo se i comuni scelti cambiano. Il browser, togliendo e rimettendo le opzioni,
        // può lasciare scelta l'ultima: il campo torna vuoto.
        if (scelti.join(' ') !== esclusi) {
            esclusi = scelti.join(' ');
            select.replaceChildren(...[vuota].filter(Boolean), ...tutte.filter(opzione => !scelti.includes(opzione.value)));
            select.value = '';
        }
        const pieno = codici().length >= MASSIMO_COMUNI;
        const testo = campoTesto();
        if (testo) testo.disabled = bloccati || pieno;
        if (aiuto) aiuto.textContent = pieno ? `Hai ${MASSIMO_COMUNI} comuni: per aggiungerne un altro togline uno.` : AIUTO_COMUNI;
        for (const togli of elenco.querySelectorAll('.comune-lavoro-togli')) togli.disabled = bloccati;
    };
    const modificato = messaggio => {
        if (annuncio) annuncio.textContent = messaggio;
    };

    select.addEventListener('change', () => {
        const codice = select.value;
        if (!codice || bloccati || codici().length >= MASSIMO_COMUNI) return;
        elenco.append(pillolaComune(codice, nomi.get(codice) ?? codice));
        select.value = '';
        select.dispatchEvent(new Event('change'));
        aggiorna();
        modificato(`${nomi.get(codice) ?? codice} aggiunto.`);
    });
    elenco.addEventListener('click', evento => {
        const voce = evento.target.closest?.('.comune-lavoro-togli')?.closest('.comune-lavoro');
        if (!voce || bloccati) return;
        // Il fuoco passa alla pillola seguente, o al campo per aggiungere se era l'ultima.
        const seguente = aggiunti()[aggiunti().indexOf(voce) + 1];
        voce.remove();
        aggiorna();
        (seguente?.querySelector('.comune-lavoro-togli') ?? campoTesto())?.focus?.();
        modificato(`${nomi.get(voce.dataset.codice) ?? voce.dataset.codice} tolto.`);
    });
    aggiorna();

    return {
        codici,
        modificati: () => insieme(codici()) !== riferimento,
        blocca(valore) {
            bloccati = valore;
            aggiorna();
        },
        mostra(salvati) {
            for (const voce of aggiunti()) voce.remove();
            elenco.append(...salvati.map(({ codice, nome }) => pillolaComune(codice, nome)));
            riferimento = insieme(codici());
            aggiorna();
        },
        focus: () => campoTesto()?.focus?.()
    };
}

/**
 * Un profilo cambiato altrove (un'altra scheda, un altro dispositivo) si rilegge da solo, ma solo se qui il modulo è
 * fermo: nome, cognome e comuni come all'ultimo salvataggio, nessun campo in uso, nessun salvataggio in corso. Un
 * segnale arrivato con il modulo in uso si recupera appena il fuoco esce dal modulo o il salvataggio finisce.
 *
 * @param {Document} [doc]
 * @param {{api?: typeof api, collegaComune?: typeof collegaCampoComune, segui?: typeof iscrivi}} [dipendenze]
 *     sostituibili nei test
 */
export function collegaProfiloOperatore(doc = document,
    { api: chiamata = api, collegaComune = collegaCampoComune, segui = iscrivi } = {}) {
    const modulo = doc.getElementById('modulo-profilo-operatore');
    if (!modulo) return;
    // Il modulo copre due schede del profilo, ognuna con il suo «Salva»: l'esito compare accanto a quello premuto.
    const invio = modulo.querySelector('button[type="submit"]');
    const invii = () => [...(modulo.querySelectorAll?.('button[type="submit"]') ?? [invio])];
    const esitoDi = pulsante => pulsante?.closest?.('.form-submit')?.querySelector('.picus-esito')
        ?? modulo.querySelector('.form-submit .picus-esito');
    const esitoComuni = modulo.querySelector('[data-comuni]')?.closest?.('[role="tabpanel"]')
        ?.querySelector('.form-submit .picus-esito');
    let esito = esitoDi(null);
    const campo = nome => modulo.elements.namedItem(nome);
    const comuni = collegaComuniLavoro(modulo, esitoComuni ?? esito, collegaComune);
    const scritti = () => Object.fromEntries(Object.keys(CAMPI).map(nome => [nome, campo(nome).value]));
    let salvati = scritti();
    const mostra = profilo => {
        for (const nome of Object.keys(CAMPI)) campo(nome).value = profilo?.[nome] ?? campo(nome).value;
        if (Array.isArray(profilo?.altriComuni)) comuni?.mostra(profilo.altriComuni);
        salvati = scritti();
        aggiornaTestata(doc, `${campo('nome').value} ${campo('cognome').value}`);
    };

    modulo.addEventListener('submit', async evento => {
        evento.preventDefault();
        if (invio.disabled) return;
        esito = esitoDi(evento.submitter);
        pulisciErroriForm(modulo);
        const valori = Object.fromEntries(Object.keys(CAMPI).map(nome => [nome, campo(nome).value.trim()]));
        const mancanti = Object.fromEntries(Object.entries(CAMPI).filter(([nome]) => !valori[nome]));
        if (Object.keys(mancanti).length) {
            mostraEsito(esito, '');
            mostraErroriForm(modulo, mancanti);
            mostraSchedaDelPrimoErrore(modulo, doc);
            return;
        }
        const campi = Object.keys(CAMPI).map(campo);
        // Senza modifiche i comuni restano fuori dal corpo e il server li lascia come sono.
        const corpo = comuni?.modificati() ? { ...valori, comuni: comuni.codici() } : valori;
        rilettura.salva();
        for (const pulsante of invii()) pulsante.disabled = true;
        blocca(modulo, campi, true);
        comuni?.blocca(true);
        mostraAttesa(esito, 'Salvataggio');
        try {
            mostra(await chiamata(URL_PROFILO, { method: 'PUT', body: corpo }));
            // Il profilo mostra già i dati salvati: basta la spunta sul pulsante premuto.
            mostraEsito(esito, '');
            mostraFatto(evento.submitter ?? invio, 'Salvato');
        } catch (causa) {
            const errori = Object.keys(causa?.campi ?? {});
            if (errori.some(nome => nome in CAMPI || nome === CAMPO_COMUNI)) {
                mostraEsito(esito, '');
                mostraErroriForm(modulo, causa.campi);
                mostraSchedaDelPrimoErrore(modulo, doc);
                if (!errori.some(nome => nome in CAMPI)) comuni?.focus();
            } else {
                mostraEsito(esito, causa?.message || 'Profilo non salvato. Riprova.',
                    { errore: true, mostraLogin: causa?.stato === 401 });
            }
        } finally {
            blocca(modulo, campi, false);
            comuni?.blocca(false);
            for (const pulsante of invii()) pulsante.disabled = false;
        }
        await rilettura.riprova();
    });

    const fermo = (fuocoUscito = false) => !invio.disabled && (fuocoUscito || !modulo.contains?.(doc.activeElement))
        && !comuni?.modificati() && Object.keys(CAMPI).every(nome => campo(nome).value === salvati[nome]);
    const rilettura = rileggiAModuloFermo(modulo, {
        fermo, leggi: ({ automatica, signal }) => chiamata(URL_PROFILO, { automatica, signal }), mostra
    });
    segui('utenze', rilettura.segnala);
}
