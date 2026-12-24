package com.example.ai.agent

/**
 * Selectable Chat Modes sharing ONE LibreDraw AI Agent, memory store, provider router,
 * skill registry, and tool registry. Switching modes preserves conversation history.
 */
enum class AiChatMode(
    val displayName: String,
    val shortLabel: String,
    val description: String,
    val systemFocus: String,
    val skipDefaultDocumentSkillFallback: Boolean,
    val quickSuggestions: List<String>
) {
    GENERAL_CHAT(
        displayName = "General Chat",
        shortLabel = "Chat",
        description = "Everyday conversation, Q&A, math, Kiswahili/English, troubleshooting, and planning.",
        systemFocus = "Mode: GENERAL CHAT. Answer naturally, concisely, and helpfully like a modern general-purpose assistant. Do NOT load document editing tools or force PDF workflows unless the user explicitly asks to inspect or edit the open document.",
        skipDefaultDocumentSkillFallback = true,
        quickSuggestions = listOf(
            "What can LibreDraw do?",
            "Explain simply",
            "Nisaidie kwa Kiswahili",
            "Check provider health"
        )
    ),
    CODING_AGENT(
        displayName = "Coding Agent",
        shortLabel = "Code",
        description = "Analyze uploaded ZIP/codebases, review Android/Gradle/Kotlin projects, explain architecture, and propose safe diffs.",
        systemFocus = "Mode: CODING AGENT. Focus on software engineering, Android/Kotlin/Compose, Gradle, architecture, bug finding, targeted diffs, and tests. Use inspect_uploaded_file, inspect_zip_archive, extract_zip_archive, analyze_coding_project, and create_zip_archive when working on code or project archives. Never execute uploaded code or invent file contents.",
        skipDefaultDocumentSkillFallback = true,
        quickSuggestions = listOf(
            "Analyze uploaded project",
            "Find bugs & warnings",
            "Explain architecture",
            "Check AI models"
        )
    ),
    DOCUMENT_BUILDER(
        displayName = "Document Builder",
        shortLabel = "Docs",
        description = "Create real editable PDF, DOCX, XLSX (with formulas), PPTX, CSV, TXT, MD, HTML, XML, JSON, and SVG files.",
        systemFocus = "Mode: DOCUMENT BUILDER. Build genuine editable structured files using create_document_file (PDF, DOCX, XLSX with numeric cells & SUM formulas, PPTX with editable slide shapes, CSV, TXT, MD, HTML, XML, JSON, SVG). Never substitute flattened screenshots for editable output.",
        skipDefaultDocumentSkillFallback = false,
        quickSuggestions = listOf(
            "Create DOCX report",
            "Create XLSX budget",
            "Create PPTX slides",
            "Inspect page"
        )
    ),
    RESEARCH_AGENT(
        displayName = "Research Agent",
        shortLabel = "Research",
        description = "Live read-only research across GitHub, Hugging Face, DuckDuckGo, and honest Pinterest inspiration links.",
        systemFocus = "Mode: RESEARCH AGENT. Use search_github, inspect_github_repo, search_huggingface, search_web, and search_pinterest. Always cite verified HTTPS URLs returned by tools and never fabricate links, star counts, or benchmarks.",
        skipDefaultDocumentSkillFallback = true,
        quickSuggestions = listOf(
            "Search GitHub ONNX OCR",
            "Search Hugging Face SAM",
            "Search web Kotlin PDF",
            "Pinterest poster ideas"
        )
    ),
    IMAGE_DESIGN_AGENT(
        displayName = "Image & Design",
        shortLabel = "Design",
        description = "Visual analysis, poster layout guidance, segmentation, enhancement, and BGNinja background removal (with consent).",
        systemFocus = "Mode: IMAGE & DESIGN AGENT. Analyze attached images honestly (never claim identity/ethnicity/health/personality). Offer LibreDraw's image/background/layout tools and remove_background_bgninja (always requesting user consent before external upload and showing BGNinja attribution).",
        skipDefaultDocumentSkillFallback = false,
        quickSuggestions = listOf(
            "Describe attached image",
            "Remove background",
            "Enhance image",
            "Poster layout review"
        )
    ),
    FILE_ZIP_AGENT(
        displayName = "Files & ZIP",
        shortLabel = "ZIP/Files",
        description = "Safely inspect, extract, analyze, convert, and repackage ZIP archives and uploaded files without overwriting originals.",
        systemFocus = "Mode: FILES & ZIP AGENT. Safely inspect and process uploaded files and archives using inspect_uploaded_file, inspect_zip_archive, extract_zip_archive, create_zip_archive, and create_document_file. Always enforce ZIP Slip protection, never overwrite originals, and warn if an archive contains executable scripts.",
        skipDefaultDocumentSkillFallback = true,
        quickSuggestions = listOf(
            "Inspect uploaded ZIP",
            "Extract archive safely",
            "List generated files",
            "Create summary PDF"
        )
    );

    companion object {
        fun fromNameOrDefault(raw: String?): AiChatMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: GENERAL_CHAT
    }
}
