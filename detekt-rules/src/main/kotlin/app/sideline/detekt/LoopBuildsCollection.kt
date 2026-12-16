package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Configuration
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtBreakExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtContinueExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtForExpression
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtWhenExpression
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.getPrevSiblingIgnoringWhitespaceAndComments

/**
 * Reports a `for` loop whose only effect is to add to a local collection that the statement just before it makes
 * with one of [collectionFactories], as in `val names = mutableListOf<String>()` followed by
 * `for (row in rows) if (row.isActive) names += row.name`: a pipeline written out by hand. Adding is `+=`, `[key] =`
 * or a call of one of [addingFunctions] on the collection. Besides adding, the loop may keep values in local
 * variables, choose with `if` and `when`, skip with `continue`, stop with `break`, hand a value to `let`, and nest
 * another `for` that does the same; anything else, such as a call of another function, is an effect of its own. A loop
 * that reads the collection, as in `if (row !in names)`, builds on what it has added so far, and is left alone.
 *
 * A loop that builds a collection becomes a pipeline of filter, map, sortedBy and take.
 */
class LoopBuildsCollection(config: Config) : Rule(config, "A loop that only builds a collection should be a pipeline.") {
    @Configuration("Names of the functions and constructors that make a mutable collection")
    private val collectionFactories: List<String> by config(
        listOf(
            "mutableListOf", "mutableSetOf", "mutableMapOf", "arrayListOf", "hashSetOf", "linkedSetOf", "hashMapOf", "linkedMapOf",
            "ArrayList", "HashSet", "LinkedHashSet", "HashMap", "LinkedHashMap",
        ),
    )

    @Configuration("Names of the collection's functions that add to it")
    private val addingFunctions: List<String> by config(listOf("add", "addAll", "put", "putAll", "set", "getOrPut"))

    override fun visitForExpression(expression: KtForExpression) {
        super.visitForExpression(expression)
        val collection = expression.getPrevSiblingIgnoringWhitespaceAndComments() as? KtProperty
        val name = collection?.takeIf { property -> property.isLocal && property.isMadeByFactory() }?.name ?: return
        val mentions = expression.collectDescendantsOfType<KtNameReferenceExpression> { reference -> reference.getReferencedName() == name }
        val onlyAdds = mentions.isNotEmpty() && mentions.all { mention -> mention.isAddedTo() } && expression.body?.onlyAddsTo(name) == true
        if (onlyAdds) {
            report(
                Finding(
                    entity = Entity.from(expression),
                    message = "This loop only adds to '$name', which the line before it makes. " +
                        "Build '$name' with a pipeline instead, such as filter, map, sortedBy and take.",
                ),
            )
        }
    }

    // Whether everything this statement does, if anything, is adding to [name].
    private fun KtExpression.onlyAddsTo(name: String): Boolean = when (val statement = KtPsiUtil.deparenthesize(this)) {
        null, is KtContinueExpression, is KtBreakExpression -> true
        is KtProperty -> statement.isLocal
        is KtBlockExpression -> statement.statements.all { inner -> inner.onlyAddsTo(name) }
        is KtIfExpression -> listOfNotNull(statement.then, statement.`else`).all { branch -> branch.onlyAddsTo(name) }
        is KtWhenExpression -> statement.entries.all { entry -> entry.expression?.onlyAddsTo(name) != false }
        is KtForExpression -> statement.body?.onlyAddsTo(name) != false
        is KtQualifiedExpression -> statement.isAddingTo(name) || statement.lambdaOfLet()?.onlyAddsTo(name) == true
        is KtBinaryExpression -> statement.isAddingTo(name)
        else -> false
    }

    private fun KtProperty.isMadeByFactory(): Boolean = (KtPsiUtil.deparenthesize(initializer) as? KtCallExpression)?.calleeExpression?.text in collectionFactories

    // Whether this mention of the collection is what an adding call, `+=` or `[key] =` adds to.
    private fun KtNameReferenceExpression.isAddedTo(): Boolean = when (val parent = parent) {
        is KtQualifiedExpression -> parent.receiverExpression == this && parent.isAddingTo(getReferencedName())
        is KtBinaryExpression -> parent.left == this && parent.isAddingTo(getReferencedName())
        is KtArrayAccessExpression -> parent.arrayExpression == this && (parent.parent as? KtBinaryExpression)?.takeIf { assignment -> assignment.left == parent }?.isAddingTo(getReferencedName()) == true
        else -> false
    }

    // names.add(name), names.put(key, value) and the like.
    private fun KtQualifiedExpression.isAddingTo(name: String): Boolean {
        val call = selectorExpression as? KtCallExpression ?: return false
        return receiverExpression.isNamed(name) && call.calleeExpression?.text in addingFunctions
    }

    // names += name or names[key] = value.
    private fun KtBinaryExpression.isAddingTo(name: String): Boolean = when (operationToken) {
        KtTokens.PLUSEQ -> left.isNamed(name)
        KtTokens.EQ -> (left as? KtArrayAccessExpression)?.arrayExpression.isNamed(name)
        else -> false
    }
}

private fun KtExpression?.isNamed(name: String): Boolean = (this as? KtNameReferenceExpression)?.getReferencedName() == name

// The body of the lambda in `value.let { }` or `value?.let { }`.
private fun KtQualifiedExpression.lambdaOfLet(): KtExpression? {
    val call = selectorExpression as? KtCallExpression ?: return null
    return call.takeIf { let -> let.calleeExpression?.text == "let" }?.lambdaArguments?.singleOrNull()?.getLambdaExpression()?.bodyExpression
}
