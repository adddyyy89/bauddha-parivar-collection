import 'dart:async';
import 'dart:convert';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:permission_handler/permission_handler.dart';

void main() => runApp(const SmsToSheetsApp());

class SmsToSheetsApp extends StatelessWidget {
  const SmsToSheetsApp({super.key});
  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'SMS to Sheets',
      theme: ThemeData(colorSchemeSeed: Colors.indigo, useMaterial3: true),
      home: const MainShell(),
    );
  }
}

// ─── Data models ───────────────────────────────────────────────────────────

class CreditRecord {
  final String name, phone, txnId, date, processedAt, status, note;
  final double amount;
  const CreditRecord({required this.name, required this.phone,
      required this.amount, required this.txnId, required this.date,
      required this.processedAt, required this.status, required this.note});
  factory CreditRecord.fromMap(Map m) => CreditRecord(
      name: m['name'] ?? '', phone: m['phone'] ?? '',
      amount: (m['amount'] as num? ?? 0).toDouble(),
      txnId: m['txnId'] ?? '', date: m['date'] ?? '',
      processedAt: m['processedAt'] ?? '', status: m['status'] ?? '',
      note: m['note'] ?? '');
  bool get hasNote => note.isNotEmpty && status != 'Credited';
}

class SyncStatus {
  final int total, synced, failed;
  final bool running;
  final String statusText;
  final List<Map> failedDetails;
  const SyncStatus({required this.total, required this.synced,
      required this.failed, required this.running,
      required this.statusText, required this.failedDetails});
  factory SyncStatus.empty() => const SyncStatus(
      total: 0, synced: 0, failed: 0, running: false,
      statusText: '', failedDetails: []);
}

class PendingMember {
  final String name, phone;
  final double totalPending;
  final List<Map> months;
  const PendingMember({required this.name, required this.phone,
      required this.totalPending, required this.months});
}

// ─── Shell with bottom nav ─────────────────────────────────────────────────

class MainShell extends StatefulWidget {
  const MainShell({super.key});
  @override State<MainShell> createState() => _MainShellState();
}

class _MainShellState extends State<MainShell> {
  int _tab = 0;
  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: IndexedStack(
        index: _tab,
        children: const [SyncPage(), HistoryPage(), PendingPage()],
      ),
      bottomNavigationBar: NavigationBar(
        selectedIndex: _tab,
        onDestinationSelected: (i) => setState(() => _tab = i),
        destinations: const [
          NavigationDestination(icon: Icon(Icons.sync), label: 'Sync'),
          NavigationDestination(icon: Icon(Icons.history), label: 'History'),
          NavigationDestination(icon: Icon(Icons.pending_actions), label: 'Pending'),
        ],
      ),
    );
  }
}

// ─── Shared channel ────────────────────────────────────────────────────────

const _ch = MethodChannel('com.example.sms_to_sheets/scan');

// ─────────────────────────────────────────────────────────────────────────
// TAB 1: Sync
// ─────────────────────────────────────────────────────────────────────────

class SyncPage extends StatefulWidget {
  const SyncPage({super.key});
  @override State<SyncPage> createState() => _SyncPageState();
}

class _SyncPageState extends State<SyncPage> {
  final _urlCtrl = TextEditingController();
  bool _permsGranted = false;
  SyncStatus _sync = SyncStatus.empty();
  Timer? _pollTimer;

  @override
  void initState() {
    super.initState();
    _init();
  }

  @override
  void dispose() {
    _pollTimer?.cancel();
    _urlCtrl.dispose();
    super.dispose();
  }

  Future<void> _init() async {
    await _checkPerms();
    try {
      final Map cfg = await _ch.invokeMethod('getConfig');
      setState(() => _urlCtrl.text = cfg['webAppUrl'] ?? '');
      if (cfg['syncRunning'] == true) _startPolling();
    } catch (_) {}
    await _refreshSyncStatus();
  }

  Future<void> _checkPerms() async {
    final s = await Permission.sms.status;
    final n = await Permission.notification.status;
    setState(() => _permsGranted = s.isGranted && (n.isGranted || n.isLimited));
  }

  Future<void> _requestPerms() async {
    await [Permission.sms, Permission.notification].request();
    await _checkPerms();
  }

  Future<void> _saveUrl() async {
    await _ch.invokeMethod('saveConfig', {'webAppUrl': _urlCtrl.text.trim()});
  }

  Future<void> _startSync() async {
    if (!_permsGranted) { await _requestPerms(); if (!_permsGranted) return; }
    if (_urlCtrl.text.trim().isEmpty) {
      _snack('Enter the Web App URL first.'); return;
    }
    await _saveUrl();
    await _ch.invokeMethod('startSync');
    await _refreshSyncStatus();
    _startPolling();
  }

  void _startPolling() {
    _pollTimer?.cancel();
    _pollTimer = Timer.periodic(const Duration(seconds: 2), (_) async {
      await _refreshSyncStatus();
      if (!_sync.running) _pollTimer?.cancel();
    });
  }

  Future<void> _refreshSyncStatus() async {
    try {
      final Map raw = await _ch.invokeMethod('getSyncStatus');
      List<Map> fd = [];
      try {
        final decoded = jsonDecode(raw['failedDetails'] ?? '[]') as List;
        fd = decoded.cast<Map>();
      } catch (_) {}
      setState(() {
        _sync = SyncStatus(
          total: raw['total'] as int? ?? 0,
          synced: raw['synced'] as int? ?? 0,
          failed: raw['failed'] as int? ?? 0,
          running: raw['running'] as bool? ?? false,
          statusText: raw['status'] as String? ?? '',
          failedDetails: fd,
        );
      });
    } catch (_) {}
  }

  void _snack(String msg) => ScaffoldMessenger.of(context)
      .showSnackBar(SnackBar(content: Text(msg)));

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('Sync Inbox')),
      body: SingleChildScrollView(
        padding: const EdgeInsets.all(16),
        child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: [
          // URL field
          Text('Apps Script Web App URL',
              style: Theme.of(context).textTheme.labelLarge),
          const SizedBox(height: 4),
          TextField(
            controller: _urlCtrl,
            decoration: const InputDecoration(
              border: OutlineInputBorder(), isDense: true,
              hintText: 'https://script.google.com/macros/s/.../exec'),
            keyboardType: TextInputType.url,
            onChanged: (_) => _saveUrl(),
          ),
          const SizedBox(height: 4),
          Text('Shared secret is set in AppConstants.java at build time.',
              style: Theme.of(context).textTheme.bodySmall
                  ?.copyWith(color: Theme.of(context).colorScheme.outline)),
          const SizedBox(height: 16),

          // Permissions banner
          if (!_permsGranted)
            Padding(
              padding: const EdgeInsets.only(bottom: 12),
              child: FilledButton.tonalIcon(
                onPressed: _requestPerms,
                icon: const Icon(Icons.lock_open, size: 18),
                label: const Text('Grant SMS permissions'),
              ),
            ),

          // Sync button
          FilledButton.icon(
            onPressed: _sync.running ? null : _startSync,
            icon: _sync.running
                ? const SizedBox(width: 18, height: 18,
                    child: CircularProgressIndicator(strokeWidth: 2, color: Colors.white))
                : const Icon(Icons.sync),
            label: Text(_sync.running ? 'Syncing…' : 'Sync Inbox Now'),
          ),
          const SizedBox(height: 16),

          // Status card
          if (_sync.statusText.isNotEmpty) _buildStatusCard(),
        ]),
      ),
    );
  }

  Widget _buildStatusCard() {
    final cs = Theme.of(context).colorScheme;
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          Text(_sync.statusText,
              style: Theme.of(context).textTheme.titleSmall),
          const SizedBox(height: 12),
          Row(children: [
            _statChip('Found',    _sync.total,  cs.primaryContainer, cs.primary),
            const SizedBox(width: 8),
            _statChip('Synced',   _sync.synced, Colors.green.shade100, Colors.green.shade800),
            const SizedBox(width: 8),
            _statChip('Errors',   _sync.failed, cs.errorContainer, cs.error),
          ]),
          if (_sync.failedDetails.isNotEmpty) ...[
            const SizedBox(height: 12),
            const Divider(),
            Text('Not synced details',
                style: Theme.of(context).textTheme.labelMedium),
            const SizedBox(height: 4),
            ..._sync.failedDetails.map((fd) => Padding(
              padding: const EdgeInsets.symmetric(vertical: 2),
              child: Row(children: [
                Icon(Icons.error_outline, size: 16,
                    color: Theme.of(context).colorScheme.error),
                const SizedBox(width: 6),
                Expanded(child: Text(
                  '${fd['name']} — ₹${fd['amount']} — ${fd['reason']}',
                  style: Theme.of(context).textTheme.bodySmall,
                )),
              ]),
            )),
          ],
        ]),
      ),
    );
  }

  Widget _statChip(String label, int value, Color bg, Color fg) {
    return Expanded(
      child: Container(
        padding: const EdgeInsets.symmetric(vertical: 8),
        decoration: BoxDecoration(color: bg, borderRadius: BorderRadius.circular(8)),
        child: Column(children: [
          Text('$value',
              style: TextStyle(fontWeight: FontWeight.bold, fontSize: 20, color: fg)),
          Text(label,
              style: TextStyle(fontSize: 11, color: fg)),
        ]),
      ),
    );
  }
}

// ─────────────────────────────────────────────────────────────────────────
// TAB 2: History
// ─────────────────────────────────────────────────────────────────────────

class HistoryPage extends StatefulWidget {
  const HistoryPage({super.key});
  @override State<HistoryPage> createState() => _HistoryPageState();
}

class _HistoryPageState extends State<HistoryPage> {
  List<CreditRecord> _records = [];
  bool _loading = true;

  @override
  void initState() { super.initState(); _load(); }

  Future<void> _load() async {
    setState(() => _loading = true);
    try {
      final List raw = await _ch.invokeMethod('getHistory');
      setState(() => _records = raw.map((e) => CreditRecord.fromMap(e as Map)).toList());
    } catch (_) {}
    setState(() => _loading = false);
  }

  Future<void> _clear() async {
    final ok = await showDialog<bool>(context: context, builder: (_) => AlertDialog(
      title: const Text('Clear history?'),
      content: const Text('Removes local display list only. Sheet is unchanged.'),
      actions: [
        TextButton(onPressed: () => Navigator.pop(context, false), child: const Text('Cancel')),
        FilledButton(onPressed: () => Navigator.pop(context, true), child: const Text('Clear')),
      ],
    ));
    if (ok == true) {
      await _ch.invokeMethod('clearHistory');
      setState(() => _records = []);
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: Text('History (${_records.length})'),
        actions: [
          if (_records.isNotEmpty)
            IconButton(icon: const Icon(Icons.delete_sweep_outlined),
                tooltip: 'Clear', onPressed: _clear),
          IconButton(icon: const Icon(Icons.refresh), onPressed: _load),
        ],
      ),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
          : _records.isEmpty
              ? _empty()
              : RefreshIndicator(
                  onRefresh: _load,
                  child: ListView.separated(
                    itemCount: _records.length,
                    separatorBuilder: (_, __) =>
                        const Divider(indent: 16, endIndent: 16, height: 1),
                    itemBuilder: (_, i) => _tile(_records[i]),
                  )),
    );
  }

  Widget _empty() => Center(child: Column(mainAxisSize: MainAxisSize.min, children: [
    Icon(Icons.inbox_outlined, size: 56,
        color: Theme.of(context).colorScheme.outlineVariant),
    const SizedBox(height: 12),
    Text('No credits yet', style: Theme.of(context).textTheme.titleMedium),
    const SizedBox(height: 4),
    Text('Run a sync to populate history.',
        style: Theme.of(context).textTheme.bodySmall),
  ]));

  Widget _tile(CreditRecord r) {
    final warn = r.hasNote;
    final cs = Theme.of(context).colorScheme;
    return ListTile(
      leading: CircleAvatar(
        backgroundColor: warn ? cs.errorContainer : cs.primaryContainer,
        child: Icon(warn ? Icons.warning_amber : Icons.check, size: 20,
            color: warn ? cs.error : cs.primary),
      ),
      title: Text(r.name, style: const TextStyle(fontWeight: FontWeight.w600)),
      subtitle: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
        Text('${r.phone.isNotEmpty ? r.phone + "  ·  " : ""}${r.date}'),
        if (warn) Text(r.note, style: TextStyle(color: cs.error, fontSize: 12)),
      ]),
      trailing: Column(mainAxisAlignment: MainAxisAlignment.center,
          crossAxisAlignment: CrossAxisAlignment.end, children: [
        Text('₹${r.amount.toStringAsFixed(r.amount % 1 == 0 ? 0 : 2)}',
            style: TextStyle(fontWeight: FontWeight.bold, fontSize: 16,
                color: cs.primary)),
        Text(r.txnId, style: Theme.of(context).textTheme.bodySmall
            ?.copyWith(fontFamily: 'monospace')),
      ]),
      isThreeLine: warn,
    );
  }
}

// ─────────────────────────────────────────────────────────────────────────
// TAB 3: Pending members
// ─────────────────────────────────────────────────────────────────────────

class PendingPage extends StatefulWidget {
  const PendingPage({super.key});
  @override State<PendingPage> createState() => _PendingPageState();
}

class _PendingPageState extends State<PendingPage> {
  List<PendingMember> _members = [];
  bool _loading = false;
  String _error = '';
  String _search = '';

  Future<void> _fetch() async {
    setState(() { _loading = true; _error = ''; });
    try {
      final String raw = await _ch.invokeMethod('getPendingMembers', {});
      final data = jsonDecode(raw) as Map;
      if (data['status'] == 'ok') {
        final list = (data['members'] as List).cast<Map>();
        setState(() => _members = list.map((m) => PendingMember(
          name: m['name'] ?? '',
          phone: m['phone'] ?? '',
          totalPending: (m['totalPending'] as num? ?? 0).toDouble(),
          months: (m['pendingMonths'] as List? ?? []).cast<Map>(),
        )).toList());
      } else {
        setState(() => _error = data['message'] ?? 'Unknown error');
      }
    } on PlatformException catch (e) {
      setState(() => _error = e.message ?? 'Error fetching data');
    }
    setState(() => _loading = false);
  }

  List<PendingMember> get _filtered {
    if (_search.isEmpty) return _members;
    final q = _search.toLowerCase();
    return _members.where((m) =>
        m.name.toLowerCase().contains(q) ||
        m.phone.contains(q)).toList();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: Text('Pending (${_filtered.length})'),
        actions: [
          IconButton(icon: const Icon(Icons.refresh), onPressed: _fetch),
        ],
      ),
      body: Column(children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(16, 8, 16, 4),
          child: TextField(
            decoration: const InputDecoration(
              border: OutlineInputBorder(), isDense: true,
              prefixIcon: Icon(Icons.search), hintText: 'Search by name or phone'),
            onChanged: (v) => setState(() => _search = v),
          ),
        ),
        if (_members.isEmpty && !_loading)
          Expanded(child: Center(child: Column(mainAxisSize: MainAxisSize.min,
              children: [
            Icon(Icons.pending_actions, size: 56,
                color: Theme.of(context).colorScheme.outlineVariant),
            const SizedBox(height: 12),
            Text(_error.isNotEmpty ? _error : 'Tap refresh to load pending members',
                style: Theme.of(context).textTheme.bodyMedium,
                textAlign: TextAlign.center),
            const SizedBox(height: 12),
            FilledButton.icon(
              onPressed: _fetch,
              icon: _loading
                  ? const SizedBox(width: 16, height: 16,
                      child: CircularProgressIndicator(strokeWidth: 2, color: Colors.white))
                  : const Icon(Icons.refresh),
              label: const Text('Load Pending'),
            ),
          ]))),
        if (_loading && _members.isEmpty)
          const Expanded(child: Center(child: CircularProgressIndicator())),
        if (_members.isNotEmpty)
          Expanded(child: ListView.separated(
            itemCount: _filtered.length,
            separatorBuilder: (_, __) =>
                const Divider(indent: 16, endIndent: 16, height: 1),
            itemBuilder: (_, i) => _memberTile(_filtered[i]),
          )),
      ]),
    );
  }

  Widget _memberTile(PendingMember m) {
    final cs = Theme.of(context).colorScheme;
    return ExpansionTile(
      leading: CircleAvatar(
        backgroundColor: cs.errorContainer,
        child: Text('₹${m.totalPending.toInt()}',
            style: TextStyle(fontSize: 11, fontWeight: FontWeight.bold,
                color: cs.error)),
      ),
      title: Text(m.name, style: const TextStyle(fontWeight: FontWeight.w600)),
      subtitle: Text(
          '${m.phone.isNotEmpty ? m.phone + "  ·  " : ""}${m.months.length} month${m.months.length == 1 ? "" : "s"} pending'),
      children: m.months.map((mo) => ListTile(
        dense: true,
        leading: const Icon(Icons.calendar_month, size: 18),
        title: Text(mo['month'] ?? ''),
        trailing: Text(
          'Paid: ₹${mo['paid']}  Pending: ₹${mo['pending']}',
          style: TextStyle(color: cs.error, fontSize: 13,
              fontWeight: FontWeight.w500),
        ),
      )).toList(),
    );
  }
}
