/**
 * SETUP
 * -----
 * 1. Bind to your spreadsheet via Extensions > Apps Script.
 * 2. Project Settings > Script Properties > SHARED_SECRET = <your secret>
 * 3. Deploy > New deployment > Web app. Execute as: Me. Who has access: Anyone.
 * 4. Paste the /exec URL into the app's Web App URL field.
 *
 * AMOUNT DISTRIBUTION LOGIC (Feature 2)
 * --------------------------------------
 * Each member's expected contribution is Rs.100/month.
 * When a payment arrives:
 *  - If amount == 100: credit the matching FY+month cell as normal.
 *  - If amount > 100 (e.g. 200): credit the matching month with 100, then
 *    distribute the remaining 100 to the earliest empty month cell for that
 *    member (past months first, then future months). If all months are already
 *    filled with 100, add the remainder to the current month cell instead.
 *  - If amount < 100: credit the full amount to the matching month cell.
 *
 * PENDING MEMBERS QUERY (Feature 3)
 * -----------------------------------
 * A GET request with ?action=getPending returns a JSON array of members who
 * have any empty month cells in the current or past months of the active FY.
 */

var SHEET_NAME      = 'Contribution';
var LOG_SHEET_NAME  = 'SMS_Log';
var HEADER_ROW      = 3;
var FY_LABEL_ROW    = 2;
var DATA_START_ROW  = 5;
var NAME_COL        = 3;   // C
var PHONE_COL       = 6;   // F
var FIRST_MONTH_COL = 8;   // H
var EXPECTED_AMOUNT = 100;

// ─────────────────────────────────────────────
// Entry points
// ─────────────────────────────────────────────

function doPost(e) {
  var result;
  try {
    var data = JSON.parse(e.postData.contents);
    result = processDonation(data);
  } catch (err) {
    result = { status: 'error', message: err.toString() };
  }
  return ContentService.createTextOutput(JSON.stringify(result))
      .setMimeType(ContentService.MimeType.JSON);
}

function doGet(e) {
  var params = e.parameter || {};
  var secret = params.secret || '';
  var expectedSecret = PropertiesService.getScriptProperties().getProperty('SHARED_SECRET');
  if (expectedSecret && secret !== expectedSecret) {
    return ContentService.createTextOutput(JSON.stringify({ status: 'error', message: 'invalid secret' }))
        .setMimeType(ContentService.MimeType.JSON);
  }

  var action = params.action || '';
  var result;
  if (action === 'getPending') {
    result = getPendingMembers();
  } else {
    result = { status: 'error', message: 'Unknown action: ' + action };
  }
  return ContentService.createTextOutput(JSON.stringify(result))
      .setMimeType(ContentService.MimeType.JSON);
}

// ─────────────────────────────────────────────
// Process one donation POST
// ─────────────────────────────────────────────

function processDonation(data, options) {
  options = options || {};
  var sheetName    = options.sheetName    || SHEET_NAME;
  var logSheetName = options.logSheetName || LOG_SHEET_NAME;

  var expectedSecret = PropertiesService.getScriptProperties().getProperty('SHARED_SECRET');
  if (expectedSecret && data.secret !== expectedSecret) {
    return { status: 'error', message: 'invalid secret' };
  }

  var ss    = SpreadsheetApp.getActiveSpreadsheet();
  var sheet = ss.getSheetByName(sheetName);
  if (!sheet) return { status: 'error', message: 'Sheet "' + sheetName + '" not found' };

  var name   = (data.name   || '').toString().trim();
  var phone  = normalizePhone(data.phone);
  var amount = Number(data.amount) || 0;
  var txnId  = (data.txnId  || '').toString().trim();
  var txDate = data.transactionTimestamp
      ? new Date(Number(data.transactionTimestamp)) : new Date();

  var lastRow = sheet.getLastRow();
  var lastCol = sheet.getLastColumn();
  var values  = sheet.getRange(DATA_START_ROW, 1, lastRow - DATA_START_ROW + 1, lastCol).getValues();

  // ── Match the member row ──
  var chosenRowIndex = null;
  var matchNote      = '';

  var phoneMatches = [];
  if (phone && phone.length === 10) {
    for (var i = 0; i < values.length; i++) {
      if (normalizePhone(values[i][PHONE_COL - 1]) === phone) phoneMatches.push(i);
    }
  }

  if (phoneMatches.length === 1) {
    chosenRowIndex = phoneMatches[0];
    var sheetName2 = (values[chosenRowIndex][NAME_COL - 1] || '').toString();
    if (!namesReasonablyMatch(sheetName2, name)) {
      matchNote = 'Name mismatch - SMS:"' + name + '" sheet:"' + sheetName2 + '". Please verify.';
    }
  } else if (phoneMatches.length > 1) {
    var narrowed = phoneMatches.filter(function(i) {
      return namesReasonablyMatch((values[i][NAME_COL - 1] || '').toString(), name);
    });
    if (narrowed.length === 1) {
      chosenRowIndex = narrowed[0];
    } else {
      return logAndReturn(ss, data, name, phone, amount, txnId, txDate,
          'Multiple Matches', 'Phone matched ' + phoneMatches.length + ' rows.', logSheetName);
    }
  } else {
    var nameMatches = [];
    for (var j = 0; j < values.length; j++) {
      if (namesReasonablyMatch((values[j][NAME_COL - 1] || '').toString(), name)) nameMatches.push(j);
    }
    if (nameMatches.length === 1) {
      chosenRowIndex = nameMatches[0];
      matchNote = 'No phone match - matched by name only. Verify: sheet phone "' +
          values[chosenRowIndex][PHONE_COL - 1] + '" vs SMS "' + phone + '".';
    } else {
      return logAndReturn(ss, data, name, phone, amount, txnId, txDate,
          'No Match', nameMatches.length + ' name matches, 0 phone matches.', logSheetName);
    }
  }

  var targetRow = DATA_START_ROW + chosenRowIndex;

  // ── Find the primary target column (FY + month matching the SMS date) ──
  var primaryCol = findMonthColumn(sheet, txDate, lastCol);
  if (!primaryCol) {
    return logAndReturn(ss, data, name, phone, amount, txnId, txDate,
        'Error', 'No column found for this FY/month. Add the FY block to the sheet.', logSheetName);
  }

  // ── Distribute the amount across cells ──
  var details = distributeAmount(sheet, targetRow, primaryCol, amount, txDate, lastCol);

  var status = matchNote ? 'Credited (check note)' : 'Credited';
  return logAndReturn(ss, data, name, phone, amount, txnId, txDate, status,
      (matchNote ? matchNote + ' | ' : '') + details, logSheetName);
}

/**
 * Distributes 'amount' starting at the primaryCol cell for the given row.
 *
 * Rules:
 *  - Credit EXPECTED_AMOUNT (100) to the primary cell (or less if amount < 100).
 *  - If there's a remainder, fill the earliest empty month cell for this member
 *    (scanning all month columns: past empty ones first, then future ones).
 *  - If no empty cell exists, add the entire remainder to the primary cell.
 *
 * Returns a human-readable description of what was written where.
 */
function distributeAmount(sheet, row, primaryCol, amount, txDate, lastCol) {
  var details = [];
  var remaining = amount;

  // Credit up to EXPECTED_AMOUNT to the primary cell
  var primaryCell  = sheet.getRange(row, primaryCol);
  var primaryExisting = Number(primaryCell.getValue()) || 0;
  var creditToPrimary = Math.min(remaining, EXPECTED_AMOUNT);
  primaryCell.setValue(primaryExisting + creditToPrimary);
  remaining -= creditToPrimary;
  details.push('Col ' + columnLetter(primaryCol) + ': +' + creditToPrimary);

  if (remaining <= 0) return details.join(', ');

  // Find all month columns across all FY blocks and sort them chronologically
  var monthCols = getAllMonthColumns(sheet, lastCol);

  // First try empty past/current months, then future months
  var emptyCols = monthCols.filter(function(mc) {
    if (mc.col === primaryCol) return false; // already handled
    var val = Number(sheet.getRange(row, mc.col).getValue()) || 0;
    return val === 0;
  });

  // Sort: past first (by date), then future
  emptyCols.sort(function(a, b) { return a.dateMs - b.dateMs; });

  for (var i = 0; i < emptyCols.length && remaining > 0; i++) {
    var credit = Math.min(remaining, EXPECTED_AMOUNT);
    var cell = sheet.getRange(row, emptyCols[i].col);
    cell.setValue(credit);
    remaining -= credit;
    details.push('Col ' + columnLetter(emptyCols[i].col) +
        '(' + emptyCols[i].label + '): +' + credit);
  }

  // If still remaining (all month cells filled), add back to primary
  if (remaining > 0) {
    var cur = Number(primaryCell.getValue()) || 0;
    primaryCell.setValue(cur + remaining);
    details.push('Col ' + columnLetter(primaryCol) + ' (overflow): +' + remaining);
  }

  return details.join(', ');
}

/**
 * Returns all month columns across every FY block as
 * [{col, label (e.g. "Apr 2025"), dateMs}]
 */
function getAllMonthColumns(sheet, lastCol) {
  var fyRow    = sheet.getRange(FY_LABEL_ROW, FIRST_MONTH_COL, 1, lastCol - FIRST_MONTH_COL + 1).getValues()[0];
  var monthRow = sheet.getRange(HEADER_ROW,   FIRST_MONTH_COL, 1, lastCol - FIRST_MONTH_COL + 1).getValues()[0];
  var monthNames = ['Jan','Feb','Mar','Apr','May','Jun','Jul','Aug','Sep','Oct','Nov','Dec'];
  var monthIdx   = {};
  monthNames.forEach(function(m, i) { monthIdx[m] = i; });

  var result = [];
  var currentFY = '';
  for (var i = 0; i < monthRow.length; i++) {
    var fyVal = fyRow[i];
    if (fyVal !== '' && fyVal !== null && fyVal !== undefined) currentFY = fyVal.toString();
    var mon = (monthRow[i] || '').toString().trim();
    if (!monthIdx.hasOwnProperty(mon)) continue;

    var years = currentFY.match(/(\d{4})\s*[-_]\s*(\d{4})/);
    if (!years) continue;
    var fyStart = parseInt(years[1]);
    // FY starts Apr, so months Apr-Dec are in fyStart year, Jan-Mar in fyStart+1
    var mi = monthIdx[mon];
    var yr = (mi >= 3) ? fyStart : fyStart + 1; // Apr=3
    var dateMs = new Date(yr, mi, 1).getTime();
    result.push({ col: FIRST_MONTH_COL + i, label: mon + ' ' + yr, dateMs: dateMs });
  }
  return result;
}

// ─────────────────────────────────────────────
// Pending members query (GET ?action=getPending)
// ─────────────────────────────────────────────

/**
 * Returns members who have any unpaid months up to and including today.
 * Only looks at months that have already passed or are the current month.
 * Returns [{name, phone, pendingMonths: ["Apr 2025", ...], totalPending: N}]
 */
function getPendingMembers() {
  var ss    = SpreadsheetApp.getActiveSpreadsheet();
  var sheet = ss.getSheetByName(SHEET_NAME);
  if (!sheet) return { status: 'error', message: 'Sheet not found' };

  var lastRow = sheet.getLastRow();
  var lastCol = sheet.getLastColumn();
  var values  = sheet.getRange(DATA_START_ROW, 1, lastRow - DATA_START_ROW + 1, lastCol).getValues();
  var monthCols = getAllMonthColumns(sheet, lastCol);
  var nowMs     = new Date().getTime();

  // Only months that have already passed or are the current month
  var relevantCols = monthCols.filter(function(mc) { return mc.dateMs <= nowMs; });

  var pending = [];
  for (var i = 0; i < values.length; i++) {
    var memberName  = (values[i][NAME_COL  - 1] || '').toString().trim();
    var memberPhone = (values[i][PHONE_COL - 1] || '').toString().trim();
    if (!memberName) continue; // skip blank rows

    var pendingMonths = [];
    for (var j = 0; j < relevantCols.length; j++) {
      var mc  = relevantCols[j];
      var val = Number(values[i][mc.col - 1]) || 0;
      if (val < EXPECTED_AMOUNT) {
        pendingMonths.push({
          month:   mc.label,
          paid:    val,
          pending: EXPECTED_AMOUNT - val
        });
      }
    }

    if (pendingMonths.length > 0) {
      var totalPending = pendingMonths.reduce(function(s, m) { return s + m.pending; }, 0);
      pending.push({
        name:          memberName,
        phone:         memberPhone,
        pendingMonths: pendingMonths,
        totalPending:  totalPending
      });
    }
  }

  // Sort by total pending amount descending
  pending.sort(function(a, b) { return b.totalPending - a.totalPending; });
  return { status: 'ok', members: pending };
}

// ─────────────────────────────────────────────
// Helpers
// ─────────────────────────────────────────────

function findMonthColumn(sheet, date, lastCol) {
  var monthAbbrev = Utilities.formatDate(date, Session.getScriptTimeZone(), 'MMM');
  var month0      = date.getMonth();
  var year        = date.getFullYear();
  var fyStart     = month0 >= 3 ? year : year - 1;
  var fyKey       = fyStart + '-' + (fyStart + 1);

  var fyRow    = sheet.getRange(FY_LABEL_ROW, FIRST_MONTH_COL, 1, lastCol - FIRST_MONTH_COL + 1).getValues()[0];
  var monthRow = sheet.getRange(HEADER_ROW,   FIRST_MONTH_COL, 1, lastCol - FIRST_MONTH_COL + 1).getValues()[0];

  var currentLabel = '';
  for (var i = 0; i < monthRow.length; i++) {
    var fyVal = fyRow[i];
    if (fyVal !== '' && fyVal !== null) currentLabel = fyVal.toString();
    if ((monthRow[i] || '').toString().trim() === monthAbbrev) {
      var years = currentLabel.match(/(\d{4})\s*[-_]\s*(\d{4})/);
      if (years && (years[1] + '-' + years[2]) === fyKey) return FIRST_MONTH_COL + i;
    }
  }
  return null;
}

function normalizePhone(raw) {
  var digits = (raw || '').toString().replace(/\D/g, '');
  return digits.length > 10 ? digits.slice(-10) : digits;
}

function namesReasonablyMatch(a, b) {
  var clean = function(s) {
    return s.replace(/\(.*?\)/g, '').replace(/\s+/g, ' ').trim().toUpperCase();
  };
  a = clean(a); b = clean(b);
  if (!a || !b) return false;
  return a === b || a.indexOf(b) !== -1 || b.indexOf(a) !== -1;
}

function columnLetter(col) {
  var letter = '';
  while (col > 0) {
    var rem = (col - 1) % 26;
    letter = String.fromCharCode(65 + rem) + letter;
    col    = Math.floor((col - 1) / 26);
  }
  return letter;
}

function logAndReturn(ss, data, name, phone, amount, txnId, txDate, status, details, logSheetName) {
  logSheetName = logSheetName || LOG_SHEET_NAME;
  var logSheet = ss.getSheetByName(logSheetName);
  if (!logSheet) {
    logSheet = ss.insertSheet(logSheetName);
    logSheet.appendRow(['Processed At','SMS Date','Name','Phone','Amount','Transaction ID','Status','Details','Raw Message']);
  }
  logSheet.appendRow([new Date(), txDate, name, phone, amount, txnId, status, details, data.rawBody || '']);
  return { status: status, message: details };
}

// ─────────────────────────────────────────────
// Manual setup helpers
// ─────────────────────────────────────────────

function setupLogSheet() {
  var ss       = SpreadsheetApp.getActiveSpreadsheet();
  var logSheet = ss.getSheetByName(LOG_SHEET_NAME) || ss.insertSheet(LOG_SHEET_NAME);
  logSheet.appendRow(['Processed At','SMS Date','Name','Phone','Amount','Transaction ID','Status','Details','Raw Message']);
}

// ─────────────────────────────────────────────
// End-to-end test
// ─────────────────────────────────────────────

function runEndToEndTest() {
  var ss          = SpreadsheetApp.getActiveSpreadsheet();
  var sourceSheet = ss.getSheetByName(SHEET_NAME);
  if (!sourceSheet) throw new Error('Sheet "' + SHEET_NAME + '" not found');

  cleanupEndToEndTest();

  var testSheet = sourceSheet.copyTo(ss);
  testSheet.setName('Contribution_TEST');

  var testRow   = testSheet.getLastRow() + 1;
  var testName  = 'ZZZ TEST USER';
  var testPhone = '9999999999';
  testSheet.getRange(testRow, NAME_COL).setValue(testName);
  testSheet.getRange(testRow, PHONE_COL).setValue(testPhone);
  SpreadsheetApp.flush();

  var txDate  = new Date();
  var lastCol = testSheet.getLastColumn();
  var targetCol = findMonthColumn(testSheet, txDate, lastCol);
  if (!targetCol) {
    cleanupEndToEndTest();
    throw new Error('No column for current FY/month.');
  }

  // Test 1: exact amount
  var result1 = processDonation({
    secret: PropertiesService.getScriptProperties().getProperty('SHARED_SECRET') || '',
    name: testName, phone: testPhone, amount: 100, txnId: 'TEST-EXACT',
    transactionTimestamp: txDate.getTime(),
    rawBody: 'Dear SBI User, your A/c X0000-credited by Rs.100 on ' +
        Utilities.formatDate(txDate, Session.getScriptTimeZone(), 'ddMMMyy') +
        ' transfer from ' + testName + ' Ref No TEST-EXACT -SBI'
  }, { sheetName: 'Contribution_TEST', logSheetName: 'SMS_Log_TEST' });

  var val1 = Number(testSheet.getRange(testRow, targetCol).getValue()) || 0;
  Logger.log('Test 1 (exact 100): cell=' + val1 + ' result=' + JSON.stringify(result1));

  // Test 2: overpayment (200 → should credit 100 to primary + 100 to next empty)
  testSheet.getRange(testRow, targetCol).setValue(0); // reset
  var result2 = processDonation({
    secret: PropertiesService.getScriptProperties().getProperty('SHARED_SECRET') || '',
    name: testName, phone: testPhone, amount: 200, txnId: 'TEST-OVER',
    transactionTimestamp: txDate.getTime(), rawBody: ''
  }, { sheetName: 'Contribution_TEST', logSheetName: 'SMS_Log_TEST' });

  Logger.log('Test 2 (overpayment 200): result=' + JSON.stringify(result2));
  Logger.log(result1.status.indexOf('Credited') === 0 ? '>>> Test 1 PASS <<<' : '>>> Test 1 FAIL <<<');
  Logger.log(result2.status.indexOf('Credited') === 0 ? '>>> Test 2 PASS <<<' : '>>> Test 2 FAIL <<<');

  cleanupEndToEndTest();
}

function cleanupEndToEndTest() {
  var ss = SpreadsheetApp.getActiveSpreadsheet();
  ['Contribution_TEST', 'SMS_Log_TEST'].forEach(function(name) {
    var s = ss.getSheetByName(name);
    if (s) ss.deleteSheet(s);
  });
}
