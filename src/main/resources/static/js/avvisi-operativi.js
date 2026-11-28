import { api } from './area-client.js';

function condividi(leggi) {
    let inCorso;
    return () => {
        inCorso ??= leggi().finally(() => { inCorso = null; });
        return inCorso;
    };
}

function creaCaricamentoComuni(leggi) {
    let nomi;
    return condividi(async () => {
        if (nomi) return nomi;
        try {
            const comuni = await leggi('/api/catalogo/comuni');
            nomi = new Map(comuni.filter(comune => comune.nome).map(comune => [comune.codice, comune.nome]));
            return nomi;
        } catch {
            return new Map();
        }
    });
}

export const caricaNomiComuni = creaCaricamentoComuni(api);

export function nomeComune(codice, comuni) {
    return comuni.get(codice) || (codice ? 'Codice comune ' + codice : 'Comune non disponibile');
}

export function contattoRispondibile(dettaglio) {
    return dettaglio?.contatto.esito === 'IN_ATTESA' && dettaglio.rispondibile !== false;
}

async function leggiDettaglio(leggi, percorso) {
    try {
        return { dettaglio: await leggi(percorso) };
    } catch (causa) {
        return { errore: [403, 404].includes(causa.stato) ? 'inaccessibile' : 'temporaneo' };
    }
}

export function creaLetturaAvvisi(leggi = api) {
    const leggiAvvisi = condividi(() => leggi('/api/avvisi'));
    const caricaComuni = creaCaricamentoComuni(leggi);
    const contattiNoti = new Map();

    const disponibilita = condividi(async () => {
        const avvisi = await leggiAvvisi();
        const unici = new Map();
        for (const avviso of avvisi) {
            if (avviso.tipo === 'RICHIESTA_DISPONIBILITA' && avviso.contattoId && !unici.has(avviso.contattoId)) {
                unici.set(avviso.contattoId, avviso);
            }
        }
        for (const id of contattiNoti.keys()) {
            if (!unici.has(id)) contattiNoti.delete(id);
        }
        const [contatti, comuni] = await Promise.all([
            Promise.all(Array.from(unici, async ([id, avviso]) => {
                const precedente = contattiNoti.get(id);
                // Una risposta registrata è definitiva. Il polling rilegge i soli contatti ancora senza risposta.
                if (precedente && precedente.contatto.esito !== 'IN_ATTESA') return { avviso, dettaglio: precedente };
                const risultato = await leggiDettaglio(leggi, '/api/contatti-disponibilita/' + encodeURIComponent(id));
                if (risultato.dettaglio) contattiNoti.set(id, risultato.dettaglio);
                if (risultato.errore === 'inaccessibile') contattiNoti.delete(id);
                return risultato.errore === 'temporaneo' && precedente
                    ? { avviso, dettaglio: precedente, errore: risultato.errore }
                    : { avviso, ...risultato };
            })),
            unici.size ? caricaComuni() : new Map()
        ]);
        return {
            contatti, comuni,
            inAttesa: contatti.filter(({ dettaglio }) => contattoRispondibile(dettaglio)).length,
            incompleta: contatti.some(({ errore }) => errore === 'temporaneo')
        };
    });

    const annullamenti = condividi(async () => {
        const avvisi = (await leggiAvvisi()).filter(avviso => avviso.tipo === 'RICHIESTA_ANNULLATA')
            .sort((a, b) => Date.parse(b.registratoIl) - Date.parse(a.registratoIl));
        const [dettagli, comuni] = await Promise.all([
            Promise.all(avvisi.map(async avviso => ({
                avviso,
                ...await leggiDettaglio(leggi, '/api/richieste/' + encodeURIComponent(avviso.richiestaId))
            }))),
            avvisi.length ? caricaComuni() : new Map()
        ]);
        return { avvisi: dettagli, comuni };
    });

    return { disponibilita, annullamenti };
}

export function avviaPollingDisponibilita(aggiorna, documento = document) {
    const quandoVisibile = () => {
        if (documento.visibilityState === 'visible') aggiorna();
    };
    documento.addEventListener('visibilitychange', quandoVisibile);
    documento.defaultView?.addEventListener('pageshow', evento => {
        if (evento.persisted) quandoVisibile();
    });
    setInterval(quandoVisibile, 30000);
    quandoVisibile();
}

export function mostraContatoreDisponibilita(badge, stato, totale) {
    const numero = totale ? String(totale) : '';
    const testo = totale === 1 ? '1 richiesta di disponibilità in attesa'
        : totale > 1 ? totale + ' richieste di disponibilità in attesa'
            : 'Nessuna richiesta di disponibilità in attesa';
    badge.hidden = !totale;
    if (badge.textContent !== numero) badge.textContent = numero;
    if (stato.textContent !== testo) stato.textContent = testo;
}
