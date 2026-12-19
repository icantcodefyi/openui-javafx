import java.io.File
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import org.commonmark.ext.autolink.AutolinkExtension
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.heading.anchor.HeadingAnchorExtension
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.Code
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.Text
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer

buildscript {
    repositories {
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
    dependencies {
        val cm = "0.24.0"
        classpath("org.commonmark:commonmark:$cm")
        classpath("org.commonmark:commonmark-ext-gfm-tables:$cm")
        classpath("org.commonmark:commonmark-ext-autolink:$cm")
        classpath("org.commonmark:commonmark-ext-heading-anchor:$cm")
    }
}

val repoUrl = "https://github.com/icantcodefyi/openui-javafx"
val repoBlobBase = "$repoUrl/blob/main/"
val repoEditBase = "$repoUrl/edit/main/docs/"
val siteUrl = "https://icantcodefyi.github.io/openui-javafx/"
val javadocUrl = "https://javadoc.io/doc/io.github.icantcodefyi/openui-fx/0.7.1"
val releasesUrl = "$repoUrl/releases/latest"
val mavenCentralUrl = "https://central.sonatype.com/namespace/io.github.icantcodefyi"
val demoVideoUrl = "https://youtu.be/kqVMOjtfrvI"

data class NavItem(val label: String, val href: String, val external: Boolean = false)
data class NavGroup(val title: String, val items: List<NavItem>)
data class TocEntry(val id: String, val text: String)

val navGroups = listOf(
    NavGroup(
        "Start",
        listOf(
            NavItem("Overview", "index.html"),
            NavItem("Getting started", "getting-started.html"),
            NavItem("Embedding the view", "embedding.html"),
            NavItem("Host API", "host-api.html")
        )
    ),
    NavGroup(
        "Guides",
        listOf(
            NavItem("How streaming works", "streaming.html"),
            NavItem("Custom components", "custom-components.html"),
            NavItem("Components", "components.html"),
            NavItem("Playground", "playground.html"),
            NavItem("Monid", "monid.html")
        )
    ),
    NavGroup(
        "Proof",
        listOf(
            NavItem("Verification", "verification.html"),
            NavItem("Streaming report", "streaming-report.html"),
            NavItem("Differential report", "differential-report.html"),
            NavItem("Spec compatibility", "spec-compatibility.html"),
            NavItem("Benchmarks", "benchmarks.html"),
            NavItem("Upstream lang-core tests", "upstream-tests/lang-core.html"),
            NavItem("Upstream renderer tests", "upstream-tests/renderers.html")
        )
    ),
    NavGroup(
        "Internals",
        listOf(
            NavItem("Architecture", "architecture.html"),
            NavItem("API reference", javadocUrl, external = true)
        )
    )
)

val orderedPages = navGroups.flatMap { it.items }.filter { !it.external }

fun escapeHtml(text: String): String = buildString(text.length) {
    for (ch in text) {
        when (ch) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            else -> append(ch)
        }
    }
}

fun stripHtmlTags(html: String): String =
    html.replace(Regex("<[^>]+>"), "")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .trim()

fun extractPlainText(node: Node): String {
    val sb = StringBuilder()
    node.accept(object : AbstractVisitor() {
        override fun visit(text: Text) { sb.append(text.literal) }
        override fun visit(code: Code) { sb.append(code.literal) }
        override fun visit(softLineBreak: SoftLineBreak) { sb.append(' ') }
        override fun visit(hardLineBreak: HardLineBreak) { sb.append(' ') }
    })
    return sb.toString().trim()
}

fun rewriteRelativeUrl(rawUrl: String, sourceRelToDocs: String): String {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty() ||
        trimmed.startsWith("#") ||
        trimmed.startsWith("http://") ||
        trimmed.startsWith("https://") ||
        trimmed.startsWith("mailto:") ||
        trimmed.startsWith("data:") ||
        trimmed.startsWith("javascript:")
    ) {
        return rawUrl
    }

    val hashIdx = trimmed.indexOf('#')
    val pathPart = if (hashIdx >= 0) trimmed.substring(0, hashIdx) else trimmed
    val fragment = if (hashIdx >= 0) trimmed.substring(hashIdx) else ""
    if (pathPart.isEmpty()) return trimmed

    val sourcePathInRepo = Path.of("docs").resolve(sourceRelToDocs).normalize()
    val sourceDirInRepo = sourcePathInRepo.parent ?: Path.of("docs")
    val resolvedInRepo = sourceDirInRepo.resolve(pathPart).normalize()

    val resolvedStr = resolvedInRepo.toString().replace(File.separatorChar, '/')
    val insideDocs = resolvedStr == "docs" || resolvedStr.startsWith("docs/")

    return if (insideDocs) {
        val targetRelToDocs = if (resolvedStr == "docs") "" else resolvedStr.removePrefix("docs/")
        val rewrittenTarget = if (targetRelToDocs.endsWith(".md")) {
            targetRelToDocs.removeSuffix(".md") + ".html"
        } else {
            targetRelToDocs
        }
        val currentDirInDocs = Path.of(sourceRelToDocs).parent
        val finalRel = if (currentDirInDocs == null) {
            rewrittenTarget
        } else {
            currentDirInDocs.relativize(Path.of(rewrittenTarget)).toString().replace(File.separatorChar, '/')
        }
        finalRel + fragment
    } else {
        val cleanRepoRel = resolvedStr.removePrefix("./")
        repoBlobBase + cleanRepoRel + fragment
    }
}

val excerptCommentRegex = Regex("""<!--\s*(?:excerpt|file):[\s\S]*?-->""", RegexOption.IGNORE_CASE)
val htmlAttrRegex = Regex("""\b(href|src|srcset)\s*=\s*(?:"([^"]*)"|'([^']*)')""", RegexOption.IGNORE_CASE)

fun rewriteHtmlSnippet(html: String, sourceRelToDocs: String): String {
    val cleaned = excerptCommentRegex.replace(html, "")
    return htmlAttrRegex.replace(cleaned) { match ->
        val attr = match.groupValues[1]
        val doubleQuoted = match.groups[2] != null
        val quote = if (doubleQuoted) "\"" else "'"
        val value = if (doubleQuoted) match.groupValues[2] else match.groupValues[3]
        val rewritten = if (attr.equals("srcset", ignoreCase = true)) {
            value.split(",").joinToString(", ") { entry ->
                val parts = entry.trim().split(Regex("\\s+"), limit = 2)
                if (parts.isEmpty() || parts[0].isEmpty()) {
                    entry.trim()
                } else {
                    val url = rewriteRelativeUrl(parts[0], sourceRelToDocs)
                    if (parts.size == 2) "$url ${parts[1]}" else url
                }
            }
        } else {
            rewriteRelativeUrl(value, sourceRelToDocs)
        }
        "$attr=$quote$rewritten$quote"
    }
}

fun buildLayout(
    title: String,
    description: String,
    currentHtmlRel: String,
    rootPrefix: String,
    editUrl: String,
    bodyHtml: String,
    tocEntries: List<TocEntry>,
    isHome: Boolean
): String {
    val fullTitle = if (isHome) "OpenUI/FX — JavaFX renderer for streaming OpenUI Lang" else "$title — OpenUI/FX"

    val navHtml = buildString {
        for (group in navGroups) {
            appendLine("""      <div class="sidebar-group">""")
            appendLine("""        <h2 class="sidebar-heading">${escapeHtml(group.title)}</h2>""")
            appendLine("""        <ul class="sidebar-list">""")
            for (item in group.items) {
                val href = if (item.external) item.href else rootPrefix + item.href
                val currentAttr = if (!item.external && item.href == currentHtmlRel) """ aria-current="page"""" else ""
                val externalAttrs = if (item.external) """ target="_blank" rel="noopener"""" else ""
                appendLine("""          <li><a href="${escapeHtml(href)}"$currentAttr$externalAttrs>${escapeHtml(item.label)}</a></li>""")
            }
            appendLine("""        </ul>""")
            appendLine("""      </div>""")
        }
    }

    val pageIdx = orderedPages.indexOfFirst { it.href == currentHtmlRel }
    val prevItem = if (!isHome && pageIdx > 0) orderedPages[pageIdx - 1] else null
    val nextItem = if (!isHome && pageIdx >= 0 && pageIdx < orderedPages.lastIndex) orderedPages[pageIdx + 1] else null

    val pagerHtml = if (prevItem != null || nextItem != null) {
        buildString {
            appendLine("""      <nav class="pager" aria-label="Pagination">""")
            if (prevItem != null) {
                appendLine(
                    """        <a class="pager-link pager-prev" href="${escapeHtml(rootPrefix + prevItem.href)}">""" +
                        """<span class="pager-dir">Previous</span>""" +
                        """<span class="pager-label">${escapeHtml(prevItem.label)}</span></a>"""
                )
            }
            if (nextItem != null) {
                appendLine(
                    """        <a class="pager-link pager-next" href="${escapeHtml(rootPrefix + nextItem.href)}">""" +
                        """<span class="pager-dir">Next</span>""" +
                        """<span class="pager-label">${escapeHtml(nextItem.label)}</span></a>"""
                )
            }
            appendLine("""      </nav>""")
        }
    } else {
        ""
    }

    val tocHtml = if (!isHome && tocEntries.size >= 2) {
        buildString {
            appendLine("""    <aside class="toc" aria-label="On this page">""")
            appendLine("""      <div class="toc-inner">""")
            appendLine("""        <p class="toc-title">On this page</p>""")
            appendLine("""        <ul class="toc-list">""")
            for (entry in tocEntries) {
                appendLine("""          <li><a href="#${escapeHtml(entry.id)}">${escapeHtml(entry.text)}</a></li>""")
            }
            appendLine("""        </ul>""")
            appendLine("""      </div>""")
            appendLine("""    </aside>""")
        }
    } else {
        ""
    }

    val articleClass = if (isHome) "article home" else "article prose"

    return """<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>${escapeHtml(fullTitle)}</title>
  <meta name="description" content="${escapeHtml(description)}">
  <meta property="og:title" content="${escapeHtml(fullTitle)}">
  <meta property="og:description" content="${escapeHtml(description)}">
  <meta property="og:type" content="website">
  <meta property="og:image" content="${siteUrl}brand/social-preview.png">
  <link rel="icon" type="image/svg+xml" href="${rootPrefix}brand/icon.svg">
  <link rel="icon" type="image/png" sizes="32x32" href="${rootPrefix}brand/icons/icon-32.png">
  <link rel="stylesheet" href="${rootPrefix}assets/style.css">
</head>
<body>
  <a class="skip-link" href="#main-content">Skip to content</a>
  <header class="topbar">
    <div class="topbar-left">
      <button type="button" id="menu-toggle" class="menu-toggle" aria-label="Toggle navigation" aria-controls="sidebar" aria-expanded="false">
        <svg width="20" height="20" viewBox="0 0 20 20" fill="none" aria-hidden="true">
          <path d="M3 5.5h14M3 10h14M3 14.5h14" stroke="currentColor" stroke-width="1.5" stroke-linecap="square"/>
        </svg>
      </button>
      <a class="brand-link" href="${rootPrefix}index.html">
        <svg class="brand-mark" viewBox="0 0 64 64" fill="none" aria-hidden="true">
          <rect x="12" y="12" width="40" height="40" stroke="currentColor" stroke-width="4"/>
          <path d="M22 44V22H42V30" stroke="currentColor" stroke-width="4" stroke-linecap="square" stroke-linejoin="miter"/>
          <path d="M42 30V39" stroke="var(--pen)" stroke-width="4" stroke-linecap="butt"/>
          <circle cx="42" cy="41" r="3.4" fill="var(--pen)"/>
        </svg>
        <span>OpenUI<span class="brand-slash">/</span>FX</span>
      </a>
    </div>
    <nav class="topbar-right" aria-label="Project links">
      <a class="topbar-link" href="$javadocUrl" target="_blank" rel="noopener">Javadoc</a>
      <a class="topbar-link" href="$repoUrl" target="_blank" rel="noopener">GitHub</a>
    </nav>
  </header>
  <div class="sidebar-backdrop" id="sidebar-backdrop" aria-hidden="true"></div>
  <div class="shell">
    <nav id="sidebar" class="sidebar" aria-label="Documentation">
$navHtml    </nav>
    <main id="main-content" class="content-wrap">
      <article class="$articleClass">
$bodyHtml
        <footer class="page-footer">
$pagerHtml          <div class="footer-meta">
            <a href="${escapeHtml(editUrl)}" target="_blank" rel="noopener">Edit this page on GitHub</a>
            <span>OpenUI/FX · MIT License</span>
          </div>
        </footer>
      </article>
    </main>
$tocHtml  </div>
  <script src="${rootPrefix}assets/site.js" defer></script>
</body>
</html>
"""
}

fun buildHomeBody(): String = """
        <section class="home-hero">
          <h1 class="home-title">
            <picture class="home-lockup">
              <source media="(prefers-color-scheme: dark)" srcset="brand/lockup-dark.svg">
              <img src="brand/lockup-light.svg" alt="OpenUI/FX" width="360" height="72">
            </picture>
          </h1>
          <p class="home-lead">OpenUI/FX turns OpenUI Lang into native JavaFX controls as it streams in, so people can use a form while the model is still writing it.</p>
          <div class="home-actions">
            <a class="btn btn-primary" href="getting-started.html">Getting started</a>
            <a class="btn" href="$demoVideoUrl" target="_blank" rel="noopener">Demo video</a>
            <a class="btn" href="$releasesUrl" target="_blank" rel="noopener">Download the app</a>
          </div>
          <div class="home-links">
            <a href="$repoUrl" target="_blank" rel="noopener">GitHub</a>
            <a href="$mavenCentralUrl" target="_blank" rel="noopener">Maven Central</a>
            <a href="$javadocUrl" target="_blank" rel="noopener">Javadoc</a>
          </div>
        </section>

        <figure class="home-figure">
          <img src="media/hero.gif" alt="A passenger types Maya Chen, selects Chen and chooses Premium while OpenUI Lang streams on the right and a fare chart appears below" width="880">
          <figcaption>The field keeps focus, the caret and the selection as each chunk arrives. The cabin choice stays put as the fares load.</figcaption>
        </figure>

        <section class="home-section">
          <h2>Install</h2>
          <p>Requires JDK 17 or later and JavaFX Controls 21. Add the renderer from Maven Central with Gradle:</p>
          <pre><code class="language-kotlin">implementation("io.github.icantcodefyi:openui-fx-components:0.7.1")</code></pre>
          <details>
            <summary>Maven dependency</summary>
            <pre><code class="language-xml">&lt;dependency&gt;
  &lt;groupId&gt;io.github.icantcodefyi&lt;/groupId&gt;
  &lt;artifactId&gt;openui-fx-components&lt;/artifactId&gt;
  &lt;version&gt;0.7.1&lt;/version&gt;
&lt;/dependency&gt;</code></pre>
          </details>
          <p style="margin-top: 16px;">Or launch the Playground without cloning: <code>jbang openui@icantcodefyi/openui-javafx</code></p>
        </section>

        <section class="home-section">
          <h2>Start here</h2>
          <p>Read these in order. Each takes a few minutes.</p>
          <ul class="home-guides">
            <li>
              <a href="getting-started.html">Getting started</a>
              <span>Run a small app that streams OpenUI Lang into a window, then test it without one.</span>
            </li>
            <li>
              <a href="embedding.html">Embedding the view</a>
              <span>Connect a model, show chat replies, keep state and call your own tools.</span>
            </li>
            <li>
              <a href="custom-components.html">Custom components</a>
              <span>Add a rating widget the model can write, with a test.</span>
            </li>
            <li>
              <a href="architecture.html">Architecture</a>
              <span>How text becomes controls, and which file to open when you want to change something.</span>
            </li>
          </ul>
        </section>
""".trimIndent()

val headingRegex = Regex("""<h([234])\s+id="([^"]+)"([^>]*)>([\s\S]*?)</h\1>""")
val tableOpenRegex = Regex("""<table(\b[^>]*)>""")
val idAttrRegex = Regex("""\bid\s*=\s*"([^"]+)"""")

fun verifyGeneratedSite(siteDir: File): Int {
    val htmlFiles = siteDir.walkTopDown().filter { it.isFile && it.extension == "html" }.sortedBy { it.path }.toList()
    val canonicalRoot = siteDir.canonicalFile.toPath()

    val idsByFile = mutableMapOf<Path, Set<String>>()
    val contentsByFile = mutableMapOf<Path, String>()

    for (file in htmlFiles) {
        val text = file.readText(StandardCharsets.UTF_8)
        val path = file.canonicalFile.toPath()
        contentsByFile[path] = text
        idsByFile[path] = idAttrRegex.findAll(text).map { it.groupValues[1] }.toSet()
    }

    val errors = mutableListOf<String>()
    var checkedCount = 0

    for ((filePath, text) in contentsByFile) {
        val relFile = canonicalRoot.relativize(filePath).toString().replace(File.separatorChar, '/')
        for (match in htmlAttrRegex.findAll(text)) {
            val attr = match.groupValues[1]
            val rawValue = if (match.groups[2] != null) match.groupValues[2] else match.groupValues[3]
            val candidates = if (attr.equals("srcset", ignoreCase = true)) {
                rawValue.split(",").mapNotNull { entry ->
                    entry.trim().split(Regex("\\s+"), limit = 2).firstOrNull()?.takeIf { it.isNotEmpty() }
                }
            } else {
                listOf(rawValue.trim())
            }

            for (candidate in candidates) {
                if (candidate.isEmpty() ||
                    candidate.startsWith("http://") ||
                    candidate.startsWith("https://") ||
                    candidate.startsWith("mailto:") ||
                    candidate.startsWith("data:") ||
                    candidate.startsWith("javascript:")
                ) {
                    continue
                }
                checkedCount++
                val hashIdx = candidate.indexOf('#')
                val rawPath = if (hashIdx >= 0) candidate.substring(0, hashIdx) else candidate
                val fragment = if (hashIdx >= 0) candidate.substring(hashIdx + 1) else ""
                val decodedPath = URLDecoder.decode(rawPath, StandardCharsets.UTF_8)

                val targetPath = if (decodedPath.isEmpty()) {
                    filePath
                } else {
                    filePath.parent.resolve(decodedPath).normalize()
                }

                if (!targetPath.startsWith(canonicalRoot)) {
                    errors.add("$relFile: $attr=\"$candidate\" escapes site root")
                    continue
                }

                val targetFile = targetPath.toFile()
                if (!targetFile.isFile) {
                    errors.add("$relFile: broken $attr=\"$candidate\" (missing ${canonicalRoot.relativize(targetPath)})")
                    continue
                }

                if (fragment.isNotEmpty() && targetFile.extension == "html") {
                    val targetIds = idsByFile[targetFile.canonicalFile.toPath()].orEmpty()
                    if (fragment !in targetIds) {
                        val decodedFragment = URLDecoder.decode(fragment, StandardCharsets.UTF_8)
                        if (decodedFragment !in targetIds) {
                            errors.add("$relFile: broken anchor $attr=\"$candidate\" (no id=\"$fragment\" in ${canonicalRoot.relativize(targetPath)})")
                        }
                    }
                }
            }
        }
    }

    if (errors.isNotEmpty()) {
        throw GradleException(
            "Docs site link verification failed with ${errors.size} error(s):\n" +
                errors.joinToString("\n") { "  - $it" }
        )
    }

    return checkedCount
}

tasks.register("docsSite") {
    group = "documentation"
    description = "Render docs/ Markdown to a static documentation site in build/docs-site"

    val docsDir = rootProject.file("docs")
    val assetsSrcDir = rootProject.file("gradle/docs-site")
    val fontsSrcDir = rootProject.file("openui-fx-components/src/main/resources/dev/openuifx/components/fonts")
    val outDir = layout.buildDirectory.dir("docs-site")

    inputs.dir(docsDir)
    inputs.dir(assetsSrcDir)
    inputs.dir(fontsSrcDir)
    inputs.file(rootProject.file("gradle/docs-site.gradle.kts"))
    outputs.dir(outDir)

    doLast {
        val outputRoot = outDir.get().asFile
        if (outputRoot.exists()) {
            outputRoot.deleteRecursively()
        }
        outputRoot.mkdirs()

        // Disable Jekyll on GitHub Pages
        outputRoot.resolve(".nojekyll").writeText("")

        // Copy stylesheets and scripts
        val assetsOut = outputRoot.resolve("assets").apply { mkdirs() }
        assetsSrcDir.listFiles()?.filter { it.isFile }?.forEach { file ->
            file.copyTo(assetsOut.resolve(file.name), overwrite = true)
        }

        // Copy bundled IBM Plex fonts used by the stylesheet
        val fontsOut = assetsOut.resolve("fonts").apply { mkdirs() }
        val fontFiles = listOf(
            "IBMPlexSans-Regular.ttf",
            "IBMPlexSans-Italic.ttf",
            "IBMPlexSans-Medium.ttf",
            "IBMPlexSans-SemiBold.ttf",
            "IBMPlexSans-Bold.ttf",
            "IBMPlexMono-Regular.ttf",
            "IBMPlexMono-SemiBold.ttf",
            "OFL.txt"
        )
        for (name in fontFiles) {
            val src = fontsSrcDir.resolve(name)
            if (src.isFile) {
                src.copyTo(fontsOut.resolve(name), overwrite = true)
            }
        }

        // Copy static image and brand assets from docs/
        fun copyAssetTree(subDir: String, excludeExts: Set<String> = emptySet()) {
            val src = docsDir.resolve(subDir)
            if (!src.isDirectory) return
            val dst = outputRoot.resolve(subDir)
            src.walkTopDown().forEach { file ->
                if (file.isFile && file.extension.lowercase() !in excludeExts) {
                    val rel = file.relativeTo(src)
                    val target = dst.resolve(rel)
                    target.parentFile.mkdirs()
                    file.copyTo(target, overwrite = true)
                }
            }
        }

        copyAssetTree("media", excludeExts = setOf("mp4"))
        copyAssetTree("svg")
        copyAssetTree("brand", excludeExts = setOf("md", "icns"))
        copyAssetTree("components", excludeExts = setOf("md"))

        // Configure CommonMark parser and renderer
        val extensions = listOf(
            TablesExtension.create(),
            AutolinkExtension.create(),
            HeadingAnchorExtension.create()
        )
        val parser = Parser.builder().extensions(extensions).build()
        val renderer = HtmlRenderer.builder().extensions(extensions).build()

        val mdFiles = docsDir.walkTopDown()
            .filter { it.isFile && it.extension == "md" }
            .sortedBy { it.path }
            .toList()

        for (mdFile in mdFiles) {
            val relMd = mdFile.relativeTo(docsDir).path.replace(File.separatorChar, '/')
            val relHtml = relMd.removeSuffix(".md") + ".html"
            val depth = relHtml.count { it == '/' }
            val rootPrefix = "../".repeat(depth)

            val doc = parser.parse(mdFile.readText(StandardCharsets.UTF_8))

            // Rewrite links/images and strip excerpt/file comments in AST
            var firstH1: String? = null
            doc.accept(object : AbstractVisitor() {
                override fun visit(heading: Heading) {
                    if (heading.level == 1 && firstH1 == null) {
                        firstH1 = extractPlainText(heading)
                    }
                    visitChildren(heading)
                }

                override fun visit(link: Link) {
                    link.destination = rewriteRelativeUrl(link.destination, relMd)
                    visitChildren(link)
                }

                override fun visit(image: Image) {
                    image.destination = rewriteRelativeUrl(image.destination, relMd)
                    visitChildren(image)
                }

                override fun visit(htmlBlock: HtmlBlock) {
                    val rewritten = rewriteHtmlSnippet(htmlBlock.literal, relMd)
                    if (rewritten.isBlank()) {
                        htmlBlock.unlink()
                    } else {
                        htmlBlock.literal = rewritten
                    }
                }

                override fun visit(htmlInline: HtmlInline) {
                    val rewritten = rewriteHtmlSnippet(htmlInline.literal, relMd)
                    if (rewritten.isEmpty()) {
                        htmlInline.unlink()
                    } else {
                        htmlInline.literal = rewritten
                    }
                }
            })

            var renderedBody = renderer.render(doc)

            // Wrap tables so wide tables scroll cleanly on narrow viewports
            renderedBody = tableOpenRegex.replace(renderedBody, """<div class="table-wrap"><table$1>""")
            renderedBody = renderedBody.replace("</table>", "</table></div>")

            // Collect H2 TOC entries and add subtle section anchor links
            val tocEntries = mutableListOf<TocEntry>()
            renderedBody = headingRegex.replace(renderedBody) { match ->
                val level = match.groupValues[1]
                val id = match.groupValues[2]
                val extraAttrs = match.groupValues[3]
                val inner = match.groupValues[4]
                if (level == "2") {
                    val plain = stripHtmlTags(inner)
                    if (plain.isNotEmpty()) {
                        tocEntries.add(TocEntry(id, plain))
                    }
                }
                """<h$level id="$id"$extraAttrs>$inner<a class="heading-anchor" href="#$id" aria-label="Link to section">#</a></h$level>"""
            }

            val pageTitle = firstH1
                ?: orderedPages.firstOrNull { it.href == relHtml }?.label
                ?: mdFile.nameWithoutExtension
            val description = "OpenUI/FX documentation: $pageTitle."
            val editUrl = repoEditBase + relMd

            val html = buildLayout(
                title = pageTitle,
                description = description,
                currentHtmlRel = relHtml,
                rootPrefix = rootPrefix,
                editUrl = editUrl,
                bodyHtml = renderedBody,
                tocEntries = tocEntries,
                isHome = false
            )

            val outFile = outputRoot.resolve(relHtml)
            outFile.parentFile.mkdirs()
            outFile.writeText(html, StandardCharsets.UTF_8)
        }

        // Write dedicated landing page at index.html
        val homeHtml = buildLayout(
            title = "OpenUI/FX",
            description = "OpenUI/FX turns OpenUI Lang into native JavaFX controls as it streams in, so people can use a form while the model is still writing it.",
            currentHtmlRel = "index.html",
            rootPrefix = "",
            editUrl = "${repoEditBase}README.md",
            bodyHtml = buildHomeBody(),
            tocEntries = emptyList(),
            isHome = true
        )
        outputRoot.resolve("index.html").writeText(homeHtml, StandardCharsets.UTF_8)

        val verifiedLinks = verifyGeneratedSite(outputRoot)
        logger.lifecycle(
            "Built OpenUI/FX docs site: ${mdFiles.size + 1} HTML pages, $verifiedLinks internal links/assets verified -> ${outputRoot.absolutePath}"
        )
    }
}
