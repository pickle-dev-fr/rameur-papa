/**
 * Lien entre le Google Sheet et l'appli Rameur.
 * 1. Dans le Sheet : Extensions > Apps Script, colle ce fichier, enregistre.
 * 2. Exécute la fonction « installer » et accepte les autorisations.
 * 3. Déployer > Nouveau déploiement > Application Web, exécuter en tant que « Moi », accès « Tout le monde ».
 * 4. Recharge le Sheet : menu Rameur > Code de liaison, et colle l'adresse du déploiement.
 */
const PROGRAMME = ['Date prévue', 'Séance', 'Objectif', 'Structure', 'Statut', 'Id séance'];
const SEANCES = ['Id', 'Date', 'Séance', 'Durée (s)', 'Coups', 'Distance (m)', 'Calories (kcal)',
  'Cadence moyenne', 'Temps dans la cible (%)'];
const PHASES = ['Id séance', 'N°', 'Phase', 'Durée (s)', 'Cadence min', 'Cadence max', 'Cadence moyenne',
  'Temps dans la cible (%)', 'Coups'];
const EXEMPLE = [
  { nom: 'Échauffement', duree: '3:00', cadence: [18, 20], consigne: 'Facile, respiration calme.' },
  { repeter: 4, blocs: [
    { nom: 'Sprint', duree: '0:30', cadence: [28, 30], consigne: 'À fond, dos droit.' },
    { nom: 'Repos', duree: '1:00' }] },
  { nom: 'Bloc central', duree: '7:00', cadence: [20, 22], consigne: 'Pousse avec les jambes.' },
  { nom: 'Retour au calme', duree: '2:00', cadence: [16, 18], consigne: 'Relâche les épaules.' }
];
const AIDE = [
  ['Mode d\'emploi pour Muse'],
  ['Une séance = une seule ligne dans l\'onglet Programme. Ajoute toujours tes lignes à la fin, sans toucher aux anciennes : elles servent d\'historique.'],
  ['L\'appli prend toujours la dernière ligne remplie, sauf si son Statut est « faite » ou « annulée ». Prépare donc une seule séance à la fois, juste avant l\'entraînement.'],
  ['Colonne Date prévue : facultative. Colonne Séance : un nom court. Colonne Objectif : le but de la séance, en une phrase.'],
  ['Colonne Statut : laisse-la vide. Écris « annulée » pour qu\'une séance soit sautée. L\'appli écrit « faite », ou « illisible » avec la raison si la Structure est mal écrite : corrige alors la Structure et vide le Statut.'],
  ['Colonne Id séance : laisse-la vide. L\'appli la remplit pour relier la ligne aux onglets Séances et Phases.'],
  ['Colonne Structure : une liste JSON de blocs, dans l\'ordre, écrite dans une seule cellule.'],
  ['Bloc simple : nom, duree ("3:00" ou un nombre de secondes, de 5 s à 2 h), cadence ([18, 20] ou 20, en coups par minute, 60 au maximum), consigne (phrase courte affichée pendant le bloc). Sans cadence, le bloc est un repos.'],
  ['Bloc répété : { "repeter": 6, "blocs": [ ... ] }. Il peut contenir d\'autres blocs répétés. 200 phases au maximum une fois tout déplié.'],
  ['Exemple de Structure :'],
  [JSON.stringify(EXEMPLE)],
  ['Après la séance, l\'appli ajoute une ligne dans Séances et une ligne par phase dans Phases. Ne modifie jamais ces deux onglets : lis-les seulement.']
];

function installer() {
  const f = SpreadsheetApp.getActive();
  // Première version du script : une ligne par phase. Cet onglet ne contenait que l'exemple ou une séance à refaire.
  const ancien = f.getSheetByName('Programme');
  if (ancien && ancien.getLastRow() > 0 && ancien.getRange(1, 1, 1, 1).getValues()[0][0] === 'Séance') ancien.setName('Programme (ancien)');
  onglet_(f, 'Programme', PROGRAMME);
  onglet_(f, 'Séances', SEANCES);
  onglet_(f, 'Phases', PHASES);
  const aide = f.getSheetByName('Mode d\'emploi') || f.insertSheet('Mode d\'emploi');
  aide.clear();
  aide.getRange(1, 1, AIDE.length, 1).setValues(AIDE);
  const programme = f.getSheetByName('Programme');
  if (programme.getLastRow() < 2) {
    programme.getRange(2, 1, 1, PROGRAMME.length).setValues([['', 'Première séance', 'Prendre la machine en main', JSON.stringify(EXEMPLE), '', '']]);
  }
  const p = PropertiesService.getScriptProperties();
  if (!p.getProperty('cle')) p.setProperty('cle', Utilities.getUuid().replace(/-/g, ''));
}

function onglet_(f, nom, titres) {
  const o = f.getSheetByName(nom) || f.insertSheet(nom);
  o.getRange(1, 1, 1, titres.length).setValues([titres]).setFontWeight('bold');
  o.setFrozenRows(1);
}

function onOpen() {
  SpreadsheetApp.getUi().createMenu('Rameur').addItem('Code de liaison', 'codeDeLiaison').addToUi();
}

function codeDeLiaison() {
  const ui = SpreadsheetApp.getUi();
  const r = ui.prompt('Code de liaison', 'Colle l\'adresse du déploiement (elle finit par /exec) :', ui.ButtonSet.OK_CANCEL);
  if (r.getSelectedButton() !== ui.Button.OK) return;
  const adresse = r.getResponseText().trim();
  if (!/^https:\/\/script\.google\.com\/\S+\/exec$/.test(adresse)) {
    ui.alert('Cette adresse ne finit pas par /exec.');
    return;
  }
  ui.alert('Copie ce code dans l\'appli', adresse + '#' + PropertiesService.getScriptProperties().getProperty('cle'), ui.ButtonSet.OK);
}

/** L'appli envoie tout en POST, clé comprise, pour ne rien laisser dans les adresses. */
function doPost(e) {
  let r;
  try {
    const d = JSON.parse(e.postData.contents);
    const cle = PropertiesService.getScriptProperties().getProperty('cle');
    if (!cle || d.cle !== cle) r = { erreur: 'cle-refusee' };
    else if (d.action === 'programme') r = lireProgramme_();
    else if (d.action === 'seance') r = ajouterSeance_(d.seance);
    else if (d.action === 'supprimer') r = supprimerSeance_(d.id);
    else r = { erreur: 'action inconnue' };
  } catch (err) {
    r = { erreur: String(err && err.message || err) };
  }
  return ContentService.createTextOutput(JSON.stringify(r)).setMimeType(ContentService.MimeType.JSON);
}

/** Renvoie la prochaine séance à faire, dépliée en une simple suite de phases. */
function lireProgramme_() {
  const o = SpreadsheetApp.getActive().getSheetByName('Programme');
  const lignes = o.getLastRow() < 2 ? [] : o.getRange(2, 1, o.getLastRow() - 1, PROGRAMME.length).getValues();
  // Seule la dernière séance écrite compte : une ancienne séance jamais faite ne ressort pas.
  let i = lignes.length - 1;
  while (i >= 0 && String(lignes[i][3]).trim() === '') i--;
  const rien = { titre: '', phases: [], ignorees: [] };
  if (i < 0) return rien;
  const l = lignes[i], statut = String(l[4]).trim().toLowerCase();
  if (/^(faite?|annul)/.test(statut)) return rien;
  const titre = String(l[1]) || 'Séance de Muse';
  try {
    const phases = deplier_(JSON.parse(String(l[3])));
    if (statut) o.getRange(i + 2, 5, 1, 1).setValues([['']]);
    return { titre: titre, phases: phases, ligne: i + 2, ignorees: [] };
  } catch (err) {
    const raison = String(err && err.message || err);
    o.getRange(i + 2, 5, 1, 1).setValues([['illisible : ' + raison]]);
    return { titre: titre, phases: [], ignorees: [], message: '« ' + titre + ' » est mal écrite (' + raison + '). Demande à Muse de la corriger.' };
  }
}

function deplier_(blocs) {
  const phases = [];
  (function ajouter(liste, niveau) {
    if (!Array.isArray(liste) || !liste.length) throw new Error('il faut une liste de blocs');
    if (niveau > 5) throw new Error('trop de répétitions imbriquées');
    liste.forEach(function (b) {
      if (b === null || typeof b !== 'object') throw new Error('un bloc n\'est pas un objet');
      if ('blocs' in b) {
        const n = Number(b.repeter === undefined ? 1 : b.repeter);
        if (!(n >= 1 && n <= 100 && n % 1 === 0)) throw new Error('repeter doit être un entier de 1 à 100');
        for (let k = 0; k < n; k++) ajouter(b.blocs, niveau + 1);
        return;
      }
      const nom = String(b.nom || 'Phase ' + (phases.length + 1)), c = cadence_(b.cadence, nom);
      phases.push({ nom: nom, duree_s: duree_(b.duree, nom), cadence_min: c[0], cadence_max: c[1], consigne: String(b.consigne || '') });
      if (phases.length > 200) throw new Error('plus de 200 phases');
    });
  })(blocs, 0);
  return phases;
}

function duree_(d, nom) {
  const m = /^(\d+):([0-5]\d)$/.exec(String(d).trim());
  const s = m ? Number(m[1]) * 60 + Number(m[2]) : Math.round(Number(d === '' || d === null ? NaN : d));
  if (!(s >= 5 && s <= 7200)) throw new Error('durée incorrecte pour ' + nom);
  return s;
}

function cadence_(c, nom) {
  if (c === undefined || c === null || c === '' || c === 0) return [0, 0];
  const v = (Array.isArray(c) ? c : String(c).split(/\s*[-–]\s*/)).map(Number);
  if (v.length < 1 || v.length > 2 || v.some(function (x) { return !(x >= 5 && x <= 60); })) throw new Error('cadence incorrecte pour ' + nom);
  return [Math.round(Math.min.apply(null, v)), Math.round(Math.max.apply(null, v))];
}

/** Marque « faite » la ligne de Programme qui correspond à la séance ramée. */
function cocher_(f, s) {
  const o = f.getSheetByName('Programme');
  if (o.getLastRow() < 2) return;
  const lignes = o.getRange(2, 1, o.getLastRow() - 1, PROGRAMME.length).getValues();
  const ouverte = function (l) { return l && String(l[1] || 'Séance de Muse') === s.titre && !/^(faite?|annul)/i.test(String(l[4]).trim()); };
  let i = Number(s.ligne) - 2;
  if (!ouverte(lignes[i])) i = s.ligne === undefined ? lignes.findIndex(ouverte) : -1;
  if (i >= 0) o.getRange(i + 2, 5, 1, 2).setValues([['faite', s.id]]);
}

function ajouterSeance_(s) {
  if (!s || !/^[0-9a-f-]{36}$/.test(s.id)) throw new Error('séance invalide');
  const verrou = LockService.getScriptLock();
  verrou.waitLock(20000);
  try {
    const f = SpreadsheetApp.getActive(), o = f.getSheetByName('Séances'), n = o.getLastRow();
    // Si l'appli renvoie une séance déjà reçue, on ne l'ajoute pas deux fois.
    if (n > 1 && o.getRange(2, 1, n - 1, 1).getValues().some(function (l) { return l[0] === s.id; })) return { ok: true, deja: true };
    o.getRange(n + 1, 1, 1, SEANCES.length).setValues([[s.id, new Date(s.debut), texte_(s.titre), s.duree, s.coups,
      s.metres, s.kcal, s.cadence, vide_(s.cible)]]);
    if (s.phases.length) {
      const p = f.getSheetByName('Phases');
      p.getRange(p.getLastRow() + 1, 1, s.phases.length, PHASES.length).setValues(s.phases.map(function (x, i) {
        return [s.id, i + 1, texte_(x.nom), x.duree, x.cadence_min || '', x.cadence_max || '', vide_(x.moyenne), vide_(x.cible), x.coups];
      }));
    }
    cocher_(f, s);
    return { ok: true };
  } finally {
    verrou.releaseLock();
  }
}

/** Retire une séance de Séances et de Phases, et rouvre sa ligne dans Programme. */
function supprimerSeance_(id) {
  if (!/^[0-9a-f-]{36}$/.test(id)) throw new Error('séance invalide');
  const verrou = LockService.getScriptLock();
  verrou.waitLock(20000);
  try {
    const f = SpreadsheetApp.getActive();
    ['Séances', 'Phases'].forEach(function (nom) {
      const o = f.getSheetByName(nom), n = o.getLastRow();
      if (n < 2) return;
      const ids = o.getRange(2, 1, n - 1, 1).getValues();
      for (let i = ids.length - 1; i >= 0; i--) if (ids[i][0] === id) o.deleteRow(i + 2);
    });
    const p = f.getSheetByName('Programme'), n = p.getLastRow();
    if (n > 1) p.getRange(2, 6, n - 1, 1).getValues().forEach(function (l, i) {
      if (l[0] === id) p.getRange(i + 2, 5, 1, 2).setValues([['', '']]);
    });
    return { ok: true };
  } finally {
    verrou.releaseLock();
  }
}

function vide_(x) { return x === null || x === undefined ? '' : x; }

/** Empêche un texte commençant par = d'être pris pour une formule. */
function texte_(x) { const t = String(x); return /^[=+\-@]/.test(t) ? '\'' + t : t; }
