package dev.intellijreacttree.frontend

import com.intellij.lang.ecmascript6.psi.ES6ImportExportDeclaration
import com.intellij.lang.ecmascript6.psi.ES6ImportExportSpecifier
import com.intellij.lang.ecmascript6.psi.ES6ImportExportSpecifierAlias
import com.intellij.lang.ecmascript6.psi.ES6ImportedBinding
import com.intellij.lang.ecmascript6.psi.JSExportAssignment
import com.intellij.lang.ecmascript6.resolve.ES6PsiUtil
import com.intellij.lang.javascript.psi.JSCallExpression
import com.intellij.lang.javascript.psi.JSDestructuringObject
import com.intellij.lang.javascript.psi.JSDestructuringParameter
import com.intellij.lang.javascript.psi.JSExpression
import com.intellij.lang.javascript.psi.JSFunction
import com.intellij.lang.javascript.psi.JSFunctionExpression
import com.intellij.lang.javascript.psi.JSParameter
import com.intellij.lang.javascript.psi.JSParenthesizedExpression
import com.intellij.lang.javascript.psi.JSType
import com.intellij.lang.javascript.psi.JSVariable
import com.intellij.lang.javascript.psi.ecmal4.JSClass
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiNameIdentifierOwner
import com.intellij.psi.PsiNamedElement
import com.intellij.psi.PsiReference
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.searches.ReferencesSearch
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.xml.XmlTag
import dev.intellijreacttree.backend.GraphTraversal
import dev.intellijreacttree.shared.*

/**
 * Answers GraphTraversal's two questions from the JavaScript PSI. Create one per read action: it caches PSI by id.
 *
 * Resolve path (proved by PsiComponentGraphTest on WebStorm 262): a JSX tag's first reference resolves to the
 * declaration for unaliased named imports and dotted tags, to an ES6ImportedBinding for default imports, to an
 * ES6ImportSpecifierAlias for aliased imports, and to the tag itself when nothing matches. ReferencesSearch on a
 * declaration already follows imports and returns the JSX tags that render it.
 *
 * Declared props path (proved by PsiComponentGraphTest.testDeclaredProps on WebStorm 262): a destructured first
 * parameter's JSDestructuringObject properties; else the first parameter's getJSType().asRecordType() properties,
 * which resolves interfaces, object type aliases and intersections; for classes, the same on the first type argument
 * of the extends clause.
 */
class PsiComponentGraph(private val project: Project) {
  private val declarations = HashMap<ComponentId, PsiNamedElement>()
  private val projectScope = GlobalSearchScope.projectScope(project)

  /** The innermost React component declaration containing [offset], or null when there is none. */
  fun focusAt(file: PsiFile, offset: Int): ComponentId? {
    val leaf = file.findElementAt(offset) ?: file.findElementAt(offset - 1) ?: return null
    return enclosingComponent(leaf)?.let(::register)
  }

  fun nodeOf(id: ComponentId): GraphNode? {
    val declaration = declarations[id] ?: return null
    val classification = if (declaration is JSClass) ComponentClassification.CLASS else ComponentClassification.FUNCTION
    val location = SourceLocation(id.fileUrl, id.declarationOffset, id.declarationOffset + id.symbolName.length)
    return GraphNode(id, id.symbolName, location, classification, propNames = declaredProps(declaration))
  }

  fun directEdges(id: ComponentId, direction: GraphDirection): List<ComponentEdge> {
    val declaration = declarations[id] ?: return emptyList()
    return when (direction) {
      GraphDirection.DESCENDANTS -> PsiTreeUtil.findChildrenOfType(declaration, XmlTag::class.java)
        .filter { isComponentTag(it) && enclosingComponent(it) == declaration }
        .mapNotNull(::edgeFor)
      GraphDirection.ANCESTORS -> ReferencesSearch.search(declaration, projectScope).findAll()
        .mapNotNull { it.element as? XmlTag }
        .distinct()
        .mapNotNull(::edgeFor)
        .filter { it.childId == id }
      GraphDirection.BOTH -> directEdges(id, GraphDirection.DESCENDANTS) + directEdges(id, GraphDirection.ANCESTORS)
    }
  }

  /** One edge per JSX occurrence; the same tag always yields the same edge, whichever direction found it. */
  private fun edgeFor(tag: XmlTag): ComponentEdge? {
    val parent = enclosingComponent(tag) ?: return null
    val fileUrl = tag.containingFile.virtualFile?.url ?: return null
    val start = tag.textRange.startOffset
    val (status, child) = classify(tag)
    return ComponentEdge(
      occurrenceId = "$fileUrl:$start",
      parentId = register(parent),
      childId = child?.let(::register),
      usage = SourceLocation(fileUrl, start + 1, start + 1 + tag.name.length),
      usageName = tag.name,
      propNames = tag.attributes.mapNotNull { it.name.takeIf(String::isNotBlank) },
      status = status,
    )
  }

  private fun classify(tag: XmlTag): Pair<ResolutionStatus, PsiNamedElement?> {
    val target = tag.references.firstOrNull()?.resolve()
    if (target == null || PsiTreeUtil.isAncestor(tag, target, false)) return classifyUnresolvedMember(tag)
    var current: PsiElement = target
    var hops = 0
    while (hops++ < MAX_ALIAS_HOPS) {
      val next = when (current) {
        is ES6ImportedBinding -> current.findReferencedElements().firstOrNull()
        is ES6ImportExportSpecifierAlias -> current.findAliasedElement()
        is ES6ImportExportSpecifier -> ES6PsiUtil.resolveSymbolForSpecifier(current).firstNotNullOfOrNull { it.element }
        is JSExportAssignment -> current.expression?.let { (it as? PsiReference)?.resolve() ?: it }
        // A JSReferenceExpression; matched as PsiReference because its own type exposes an experimental interface.
        is PsiReference -> current.resolve()
        else -> return classifyDeclaration(current)
      }
      if (next == null) return (if (importsPackage(current)) ResolutionStatus.EXTERNAL else ResolutionStatus.UNRESOLVED) to null
      current = next
    }
    return ResolutionStatus.UNRESOLVED to null
  }

  /**
   * `<Ns.Member />` whose member does not resolve: a member of a package's namespace import, or a context's Provider
   * or Consumer, is a library component; anything else stays unresolved.
   */
  private fun classifyUnresolvedMember(tag: XmlTag): Pair<ResolutionStatus, PsiNamedElement?> {
    val dot = tag.name.lastIndexOf('.')
    if (dot < 0) return ResolutionStatus.UNRESOLVED to null
    if (tag.name.substring(dot + 1) in CONTEXT_MEMBERS) return ResolutionStatus.EXTERNAL to null
    val qualifier = tag.references.firstOrNull { it.rangeInElement.startOffset == 1 && it.rangeInElement.endOffset == 1 + dot }?.resolve()
    return (if (qualifier != null && importsPackage(qualifier)) ResolutionStatus.EXTERNAL else ResolutionStatus.UNRESOLVED) to null
  }

  /**
   * Library code is EXTERNAL; a component or an alias of one is RESOLVED; anything else a tag can name (a parameter,
   * a destructured prop, a variable holding a choice of components) is DYNAMIC.
   */
  private fun classifyDeclaration(element: PsiElement): Pair<ResolutionStatus, PsiNamedElement?> {
    val file = element.containingFile?.virtualFile
    if (file == null || !projectScope.contains(file) || "/node_modules/" in file.path) return ResolutionStatus.EXTERNAL to null
    val component = element as? PsiNamedElement
    return if (component != null && (isComponentDeclaration(component) || isComponentAlias(component))) ResolutionStatus.RESOLVED to component
    else ResolutionStatus.DYNAMIC to null
  }

  /** An import whose module specifier names a package rather than a relative or absolute path. */
  private fun importsPackage(element: PsiElement): Boolean {
    val module = PsiTreeUtil.getParentOfType(element, ES6ImportExportDeclaration::class.java, false)
      ?.fromClause?.referenceText?.trim('"', '\'', '`') ?: return false
    return !module.startsWith(".") && !module.startsWith("/")
  }

  private fun register(declaration: PsiNamedElement): ComponentId {
    val name = declaration.name.orEmpty()
    val offset = (declaration as? PsiNameIdentifierOwner)?.nameIdentifier?.textRange?.startOffset ?: declaration.textRange.startOffset
    val id = ComponentId(declaration.containingFile.virtualFile?.url.orEmpty(), offset, name)
    declarations[id] = declaration
    return id
  }

  private fun enclosingComponent(element: PsiElement): PsiNamedElement? =
    generateSequence(element) { if (it is PsiFile) null else it.parent }
      .filterIsInstance<PsiNamedElement>()
      .firstOrNull(::isComponentDeclaration)

  private companion object {
    const val MAX_ALIAS_HOPS = 8
    val CONTEXT_MEMBERS = setOf("Provider", "Consumer")

    fun declaredProps(declaration: PsiNamedElement): List<String> = when (declaration) {
      is JSClass -> declaration.extendsList?.members?.firstOrNull()?.typeArgumentsAsTypes?.firstOrNull()?.let(::memberNames).orEmpty()
      is JSFunction -> parameterProps(declaration)
      is JSVariable -> componentFunction(declaration.initializer)?.let(::parameterProps).orEmpty()
      else -> emptyList()
    }

    /** `{ a, b: renamed, ...rest }` yields a and b; otherwise the members of the first parameter's type. */
    fun parameterProps(function: JSFunction): List<String> {
      val props = function.parameters.firstOrNull() ?: return emptyList()
      val destructured = ((props as? JSDestructuringParameter)?.target as? JSDestructuringObject)?.properties
        ?.filterNot { it.isRest }?.mapNotNull { it.name }
      if (!destructured.isNullOrEmpty()) return destructured
      return props.jsType?.let(::memberNames).orEmpty()
    }

    fun memberNames(type: JSType): List<String> = type.asRecordType().properties.map { it.memberName }

    fun isComponentTag(tag: XmlTag) = tag.name.firstOrNull()?.isUpperCase() == true || '.' in tag.name

    /** A capitalized function declaration, class, or variable initialized with a function (possibly wrapped). */
    fun isComponentDeclaration(element: PsiNamedElement): Boolean {
      if (element.name?.firstOrNull()?.isUpperCase() != true) return false
      return when (element) {
        is JSFunctionExpression -> false
        is JSFunction, is JSClass -> true
        is JSVariable -> componentFunction(element.initializer) != null
        else -> false
      }
    }

    /**
     * A capitalized variable set to another component or to a call that makes one: `const SelectGroup = Select.Group`,
     * `const Title = styled(Heading)`. A parameter, a destructured prop, or a conditional choice is not.
     */
    fun isComponentAlias(element: PsiNamedElement): Boolean =
      element is JSVariable && element !is JSParameter && element.name?.firstOrNull()?.isUpperCase() == true &&
        element.initializer.let { it is PsiReference || it is JSCallExpression }

    /** The function in `() => …`, `function () {…}`, or wrappers such as `memo(…)`, `React.memo(…)`, `forwardRef(…)`. */
    fun componentFunction(expression: JSExpression?): JSFunction? = when (expression) {
      is JSFunctionExpression -> expression
      is JSParenthesizedExpression -> componentFunction(expression.innerExpression)
      is JSCallExpression -> componentFunction(expression.argumentList?.arguments?.firstOrNull())
      else -> null
    }
  }
}

/** The graph for the component at [offset]; must run inside a smart-mode read action. */
fun snapshotAt(project: Project, file: PsiFile, offset: Int, direction: GraphDirection, maxDepth: Int): GraphSnapshot =
  PsiComponentGraph(project).let { graph ->
    val focus = graph.focusAt(file, offset) ?: return GraphSnapshot(
      state = GraphResultState.UNSUPPORTED_FOCUS,
      warnings = listOf(GraphWarning("unsupported-focus", "Place the caret inside a React component.")),
    )
    GraphTraversal(graph::nodeOf, graph::directEdges).build(GraphQuery(focus, direction, maxDepth))
  }
