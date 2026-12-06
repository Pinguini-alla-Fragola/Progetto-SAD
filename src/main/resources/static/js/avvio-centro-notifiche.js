import { collegaCentroNotifiche } from './centro-notifiche.js';
import { avviaRichiesteNuove } from './richieste-nuove.js';

// Punto d'ingresso del centro notifiche, caricato dal frammento centro-notifiche in ogni pagina dell'area riservata.
// Al Banco mostra anche le richieste nuove sulla voce «Richieste».
if (collegaCentroNotifiche()?.area === 'banco') avviaRichiesteNuove();
