// Basic smoke test: verifies the app builds and shows its home screen.
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:sms_to_sheets/main.dart';

void main() {
  testWidgets('App builds and shows the scanning switch', (WidgetTester tester) async {
    await tester.pumpWidget(const SmsToSheetsApp());
    await tester.pumpAndSettle();

    expect(find.byType(Switch), findsOneWidget);
  });
}
