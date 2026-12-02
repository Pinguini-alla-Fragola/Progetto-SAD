import { api } from './area-client.js';
import { renderList, listRow } from './list-view.js';
import { leggiRubricaAccount } from './rubrica-banco.js';
import { recordScheda, tabellaConteggi } from './scheda-dettaglio.js';
import { el } from './dom.js';

const TIPOLOGIE = {
    INTERNO_BANCO: 'Interno del Banco',
    ESTERNO_PAGATO_BANCO: 'Esterno pagato dal Banco'
};

export function initSchedeBanco() {
    const form = document.getElementById('riepilogo-schede');
    const lista = document.getElementById('riepilogo-schede-lista');
    const totali = document.getElementById('riepilogo-schede-totali');
    const esito = document.getElementById('riepilogo-schede-esito');
    const riprova = document.getElementById('riepilogo-schede-riprova');
    if (!form || !lista || !totali || !esito || !riprova) return;
    if (form.dataset?.schedeBancoAttivo === 'true') return;
    if (form.dataset) form.dataset.schedeBancoAttivo = 'true';

    const submitBtn = form.querySelector('button[type="submit"]');
    const dettagliCache = new Map();
    let progressivo = 0;
    let ultimoPeriodo;

    const pulisciCampiErrati = () => {
        for (const campo of form.querySelectorAll('[aria-invalid]')) {
            campo.removeAttribute('aria-invalid');
        }
    };

    const mostraEsito = (testo, { errore = false, mostraLogin = false } = {}) => {
        esito.classList.toggle('picus-errore', errore);
        esito.replaceChildren();
        if (testo) esito.append(document.createTextNode(testo));
        if (mostraLogin) {
            const linkLogin = el('a', 'Accedi di nuovo', 'btn btn-secondary btn-sm');
            linkLogin.href = '/login';
            esito.append(' ', linkLogin);
        }
    };

    const pulisciRisultati = () => {
        mostraEsito('');
        riprova.hidden = true;
        for (const vista of [lista, totali]) {
            vista.hidden = true;
            vista.replaceChildren();
        }
        dettagliCache.clear();
        pulisciCampiErrati();
    };

    const renderRisultato = (anno, trimestre, riepilogo, richiestaCorrente, operatori) => {
        const schede = Array.isArray(riepilogo?.schede) ? riepilogo.schede : [];
        const conteggi = riepilogo?.conteggi && typeof riepilogo.conteggi === 'object' ? riepilogo.conteggi : {};

        const intestazionePeriodo = () => el(
            'p',
            `${trimestre}º trimestre ${anno}, ${schede.length} ${schede.length === 1 ? 'scheda ricevuta' : 'schede ricevute'}`,
            'monitoraggio-periodo'
        );

        const boxLista = el('div', null, 'report-results');
        boxLista.id = `${lista.id}-risultati`;

        lista.replaceChildren(intestazionePeriodo(), boxLista);

        const righe = schede.map(sintesi => {
            const op = operatori.get(sintesi.operatoreId);
            const nomeOperatore = op?.nome || `Operatore (${sintesi.operatoreId})`;
            const metaParti = [`${sintesi.trimestre?.anno ?? anno} · ${sintesi.trimestre?.numero ?? trimestre}º trimestre`];
            if (op?.riferimento) metaParti.push(TIPOLOGIE[op.riferimento] || op.riferimento);
            if (op?.stato === 'REVOCATO') metaParti.push('Account revocato');
            if (!op || op.omonimo) metaParti.push(`ID account ${sintesi.operatoreId}`);

            const articolo = recordScheda({
                sintesi,
                titolo: nomeOperatore,
                meta: metaParti.join(' · '),
                etichetta: `scheda di ${nomeOperatore}`,
                cache: dettagliCache,
                attuale: () => richiestaCorrente === progressivo
            });

            return listRow(articolo, {
                text: [nomeOperatore, ...metaParti, sintesi.id].join(' '),
                data: sintesi
            });
        });

        renderList(boxLista, righe, {
            searchLabel: 'Cerca operatore nell’elenco',
            placeholder: 'Nome operatore o identificativo',
            empty: 'Nessuna scheda ricevuta per il trimestre selezionato.'
        });

        const vociTotali = Object.entries(conteggi).sort(([a], [b]) => a.localeCompare(b, 'it'));
        totali.replaceChildren(intestazionePeriodo());
        if (schede.length === 0) {
            totali.append(el('p', 'Nessuna scheda ricevuta per il trimestre selezionato.', 'picus-empty'));
        } else if (vociTotali.length === 0) {
            totali.append(el(
                'p',
                'Schede ricevute presenti per il trimestre selezionato, ma nessuna voce rendicontabile nei totali.',
                'picus-empty'
            ));
        } else {
            const riquadro = el('section', null, 'report-summary');
            riquadro.append(
                el('p', 'Totali dichiarati per voce: le categorie sovrapponibili restano distinte (non indicano persone uniche). '
                    + 'Una persona può rientrare in più voci; lo 0 è un valore dichiarato.', 'picus-meta'),
                tabellaConteggi(['Voce dichiarata', 'Totale dichiarato'], vociTotali)
            );
            totali.append(riquadro);
        }
        totali.hidden = false;
        lista.hidden = false;
    };

    const consulta = async periodo => {
        const richiesta = ++progressivo;
        ultimoPeriodo = periodo;
        pulisciRisultati();

        if (submitBtn) submitBtn.disabled = true;
        mostraEsito('Caricamento schede e riepilogo…');

        try {
            const params = new URLSearchParams({
                anno: String(periodo.anno),
                trimestre: String(periodo.trimestre)
            });
            const dati = await api('/api/monitoraggio/schede-operatore/ricevute/riepilogo?' + params);
            if (richiesta !== progressivo) return;
            const vociRubrica = dati.schede?.length
                ? await api('/api/utenze/rubrica?ruolo=OPERATORE').catch(() => null)
                : [];
            if (richiesta !== progressivo) return;
            mostraEsito('');
            renderRisultato(periodo.anno, periodo.trimestre, dati, richiesta, leggiRubricaAccount('OPERATORE', vociRubrica));
        } catch (err) {
            if (richiesta !== progressivo) return;
            mostraEsito(err.message || 'Impossibile consultare il riepilogo.', {
                errore: true,
                mostraLogin: err.stato === 401
            });
            const campiErrati = err.campi ? Object.keys(err.campi) : [];
            if (campiErrati.length > 0) {
                for (const nome of campiErrati) {
                    form.elements[nome]?.setAttribute('aria-invalid', 'true');
                }
                form.elements[campiErrati[0]]?.focus();
            } else if (err.stato !== 401 && err.stato !== 403) {
                riprova.hidden = false;
            }
        } finally {
            if (submitBtn && richiesta === progressivo) submitBtn.disabled = false;
        }
    };

    form.addEventListener('submit', event => {
        event.preventDefault();
        return consulta({
            anno: form.elements.anno.value,
            trimestre: form.elements.trimestre.value
        });
    });

    form.addEventListener('input', () => {
        progressivo++;
        ultimoPeriodo = undefined;
        if (submitBtn) submitBtn.disabled = false;
        pulisciRisultati();
    });

    riprova.addEventListener('click', () => {
        if (!riprova.hidden && ultimoPeriodo) {
            return consulta(ultimoPeriodo);
        }
    });
}

if (typeof document !== 'undefined' && document.getElementById('riepilogo-schede')) {
    initSchedeBanco();
}
