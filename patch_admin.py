path = "app/src/main/java/com/example/ui/screens/AdminPanelScreen.kt"
with open(path, "r", encoding="utf-8") as f:
    content = f.read()

target1 = '"qa_sandbox" -> if (currentRole.canUseQaTools || isOwnerDeveloper) {'
replacement1 = '''"new_year_update" -> {
                                     AdminNewYearSubpageContent(
                                         newYearState = newYearState,
                                         theme = theme,
                                         cardCorner = cardCorner,
                                         subCardCorner = subCardCorner,
                                         horizPad = horizPad,
                                         onTogglePersonalPreview = { viewModel.setNewYearPersonalPreview(it) },
                                         onToggleSnowEffects = { viewModel.setNewYearSnowUserEnabled(it) },
                                         onSelectGlobalMode = { viewModel.setNewYearGlobalMode(it) },
                                         onTestSplashPreview = { activeOverlayModal = "splash_preview" },
                                         onDone = { activeSection = null }
                                     )
                                 }
                                 "qa_sandbox" -> if (currentRole.canUseQaTools || isOwnerDeveloper) {'''

if target1 in content and "new_year_update" not in content:
    content = content.replace(target1, replacement1, 1)

target2 = 'key = "qa_sandbox",'
replacement2 = '''key = "new_year_update",
                    title = "Новогоднее обновление",
                    description = "Зимняя сказка ХБ • Снегопад, гирлянды и тема оформления",
                    icon = Icons.Default.AcUnit,
                    counterLabel = newYearState.effectiveStatusLabel,
                    accentTint = Color(0xFF38BDF8)
                )
            )
            if (userRole.canUseQaTools || isOwnerDeveloper) {
                add(
                    AdminToolCardItem(
                        key = "qa_sandbox",'''

if target2 in content and "Новогоднее обновление" not in content:
    content = content.replace(target2, replacement2, 1)

target3 = 'if (activeOverlayModal == "customization") {'
replacement3 = '''if (activeOverlayModal == "splash_preview") {
            Dialog(
                onDismissRequest = { activeOverlayModal = null },
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = false
                )
            ) {
                SplashScreen(
                    isNewYearActive = true,
                    isPreviewMode = true,
                    onPreviewClose = { activeOverlayModal = null },
                    onDismiss = { activeOverlayModal = null }
                )
            }
        }

        if (activeOverlayModal == "customization") {'''

if target3 in content and "splash_preview" not in content:
    content = content.replace(target3, replacement3, 1)

with open(path, "w", encoding="utf-8") as f:
    f.write(content)
print("SUCCESS PATCHING ADMIN PANEL")
