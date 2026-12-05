#!/usr/bin/env python3
"""Add the real home-screen app grid and swipe-up app drawer gesture."""
from pathlib import Path
import sys

root = Path(sys.argv[1])
p = root / "app/src/main/java/com/mana/launcher/shell/LauncherHome.kt"
s = p.read_text(encoding="utf-8")

def once(old, new, marker):
    global s
    if marker in s:
        return
    if old not in s:
        raise SystemExit(f"Home-screen patch anchor missing: {old[:100]!r}")
    s = s.replace(old, new, 1)

once(
    "import androidx.compose.foundation.rememberScrollState\n",
    "import androidx.compose.foundation.rememberScrollState\n"
    "import androidx.compose.foundation.gestures.detectVerticalDragGestures\n"
    "import androidx.compose.ui.input.pointer.pointerInput\n",
    "import androidx.compose.foundation.gestures.detectVerticalDragGestures"
)
once(
    "    val dockApps = remember(apps) { chooseDockApps(apps) }\n",
    "    val dockApps = remember(apps) { chooseDockApps(apps) }\n"
    "    val homeApps = remember(apps, dockApps) { apps.filterNot { it in dockApps }.take(8) }\n",
    "val homeApps = remember(apps, dockApps)"
)
once(
    """            .fillMaxSize()
            .background(
""",
    """            .fillMaxSize()
            .pointerInput(showDrawer) {
                var verticalTravel = 0f
                detectVerticalDragGestures(
                    onVerticalDrag = { change, amount ->
                        verticalTravel += amount
                        change.consume()
                    },
                    onDragEnd = {
                        if (verticalTravel < -72f) showDrawer = true
                        verticalTravel = 0f
                    },
                    onDragCancel = { verticalTravel = 0f }
                )
            }
            .background(
""",
    ".pointerInput(showDrawer)"
)
once(
    """            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
""",
    """            HomeAppGrid(
                apps = homeApps,
                onLaunch = { launchApp(context, it) },
                modifier = Modifier.fillMaxWidth().height(126.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
""",
    "HomeAppGrid(\n                apps = homeApps"
)
component = '''@Composable
private fun HomeAppGrid(
    apps: List<LaunchableApp>,
    onLaunch: (LaunchableApp) -> Unit,
    modifier: Modifier = Modifier
) {
    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        modifier = modifier,
        userScrollEnabled = false,
        verticalArrangement = Arrangement.spacedBy(3.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        items(apps, key = { "home-${it.key}" }) { app ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(15.dp))
                    .clickable { onLaunch(app) }
                    .padding(vertical = 3.dp)
            ) {
                androidx.compose.foundation.Image(
                    bitmap = app.icon,
                    contentDescription = app.label,
                    modifier = Modifier.size(39.dp)
                )
                Text(
                    app.label,
                    color = MainText,
                    fontSize = 9.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1
                )
            }
        }
    }
}

'''
if "private fun HomeAppGrid(" not in s:
    anchor = "@Composable\nprivate fun DockApp(app: LaunchableApp, onClick: () -> Unit) {"
    if anchor not in s:
        raise SystemExit("HomeAppGrid insertion anchor missing")
    s = s.replace(anchor, component + anchor, 1)

p.write_text(s, encoding="utf-8")
print("Home screen grid and swipe-up app drawer gesture applied.")
