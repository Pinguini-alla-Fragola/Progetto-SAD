import { el } from './dom.js';
import { chiaveContatto } from './contatti-erogatori.js';
import { iscrivi, segnalaIndietro } from './aggiornamenti.js';
import { seguiDatiDellaPagina } from './pagina-aggiornata.js';

/** I filtri della mappa e dell'elenco non cambiano la graduatoria restituita dal Banco. */
export function quadroCarichi(candidati) {
    const voci = new Map(candidati.map((c, ordine) => [chiaveContatto(c.erogatore), { ...c, ordine }]));
    const completo = voci.size === candidati.length && candidati.every(c =>
        Number.isSafeInteger(c.caricoAppuntamenti) && c.caricoAppuntamenti >= 0
        && Number.isSafeInteger(c.praticheDaFissare) && c.praticheDaFissare >= 0
        && typeof c.caricoMinore === 'boolean');
    return {
        aggiornato: completo,
        posizione: c => voci.get(chiaveContatto(c.erogatore)).ordine,
        voce: c => voci.get(chiaveContatto(c.erogatore))
    };
}

/** Stesso testo su ogni sede e in elenco. L'assenza del dato non indica zero impegni. */
export function mostraCarico(nodo, candidato, quadro) {
    const voce = quadro.voce(candidato);
    if (!quadro.aggiornato || !voce) {
        nodo.textContent = 'Carico non aggiornato';
        return;
    }
    const n = voce.caricoAppuntamenti;
    nodo.textContent = n + (n === 1 ? ' confermato' : ' confermati') + ' · ' + voce.praticheDaFissare + ' da fissare';
    if (voce.caricoMinore) nodo.append(el('span', 'Carico minore', 'carico-minore'));
}

/** Avviso dei carichi non aggiornati, con «Riprova», anche a mappa intera dove l'elenco non è visibile. */
export function guidaCarico(riprova) {
    const box = el('div', null, 'guida-carico');
    box.tabIndex = -1;
    box.setAttribute('role', 'group');
    const conferma = el('span', 'Carichi aggiornati.');
    conferma.hidden = true;
    box.addEventListener('blur', () => {
        conferma.hidden = true;
        box.removeAttribute('aria-label');
    });
    const avviso = el('div', null, 'avviso-carico');
    avviso.setAttribute('role', 'status');
    const pulsante = el('button', 'Riprova', 'btn btn-secondary btn-sm');
    pulsante.type = 'button';
    pulsante.addEventListener('click', riprova);
    avviso.append(el('span', 'Carichi non aggiornati.'), pulsante);
    box.append(avviso, conferma);
    return { box, aggiorna: quadro => {
        // Solo la vista in cui si è premuto Riprova mostra e annuncia la conferma fino al prossimo Tab.
        const ripristinato = quadro.aggiornato && document.activeElement === pulsante;
        avviso.hidden = quadro.aggiornato;
        if (ripristinato) {
            conferma.hidden = false;
            box.setAttribute('aria-label', conferma.textContent);
            box.focus();
        } else if (!quadro.aggiornato && document.activeElement === box) {
            pulsante.focus();
        }
    } };
}

// Solo un cambiamento degli erogatori o delle loro opzioni richiede il normale riallineamento della pagina.
const firma = candidati => JSON.stringify(candidati.map(c => JSON.stringify(c.erogatore)).sort());

/**
 * Segue tutte le pratiche visibili al Banco. L'istante del prossimo ricalcolo dipende dall'orologio del
 * server. Il browser misura solo il tempo trascorso e non modifica mai i conteggi autonomamente.
 * La prima sottoscrizione precede la prima GET, così non si perdono segnali durante il caricamento.
 */
export function seguiCarichi(pagina, leggi, { segui = iscrivi, ora = () => performance.now() } = {}) {
    let timer;
    let versione = 0;
    let riferimento;
    let pubblica;
    const partenza = ora();
    const seguiti = seguiDatiDellaPagina(['catalogo', 'utenze', 'richieste'], () => rileggi(true), pagina, {
        segui: (temi, aggiorna) => segui(temi, aggiorna, { alRitorno: true })
    });

    function programma(dati, da) {
        const attesa = dati[0]?.ricalcoloTraMs;
        if (!Number.isSafeInteger(attesa) || attesa <= 0) return;
        // Per scadenze oltre il limite di setTimeout si rilegge prima, senza anticipare lo zero.
        const ritardo = Math.max(1, Math.min(2_147_483_647, attesa - (ora() - da)));
        timer = setTimeout(() => rileggi(false), ritardo);
    }

    async function rileggi(daSegnale) {
        clearTimeout(timer);
        const corrente = ++versione;
        const da = ora();
        try {
            const dati = await leggi();
            if (corrente !== versione) return riferimento;
            const nuova = firma(dati);
            if (nuova !== riferimento) {
                pubblica(null);
                if (!daSegnale) segnalaIndietro();
                return nuova;
            }
            pubblica(dati);
            programma(dati, da);
        } catch {
            if (corrente === versione) pubblica(null);
        }
        return riferimento;
    }

    return {
        avvia(candidati, aggiorna) {
            pubblica = aggiorna;
            riferimento = firma(candidati);
            programma(candidati, partenza);
            return seguiti.mostrati(riferimento);
        },
        riprova: () => rileggi(false)
    };
}
