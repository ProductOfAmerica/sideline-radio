package app.sideline.detekt

import dev.detekt.api.RuleSet
import dev.detekt.api.RuleSetId
import dev.detekt.api.RuleSetProvider

/** The project's own rules for the Kotlin conventions and the Unity and jimh.xyz guides that detekt lacks. */
class SidelineRuleSetProvider : RuleSetProvider {
    override val ruleSetId = RuleSetId("sideline")

    override fun instance(): RuleSet = RuleSet(
        ruleSetId,
        listOf(
            ::SplitOverloads,
            ::TopLevelOrder,
            ::MemberOrder,
            ::NullForError,
            ::PlaceholderFallback,
            ::NestedLambdaIt,
            ::PairTripleReturn,
            ::OperatorOverload,
            ::UnclosedCloseable,
            ::LateinitCandidate,
            ::DataClassBodyProperty,
            ::ForbiddenJvmApi,
            ::SingleLetterName,
            ::TypeInName,
            ::InterfaceIPrefix,
            ::BaseClassPrefix,
            ::VagueFileName,
            ::ElseAfterJump,
            ::ExposedMutableType,
            ::CurriedFunction,
            ::MissingTailrec,
            ::OpenDeclaration,
            ::ProtectedMember,
            ::ProtectedVar,
            ::ExtendsProjectClass,
            ::UnsupportedOperationThrow,
            ::ForbiddenPackage,
            ::CompositionRootParameter,
            ::AbbreviatedName,
            ::TimeAsNumber,
            ::UnitlessConstant,
            ::DeepNesting,
            ::MissingGuardClause,
            ::LongLoopOrBranch,
            ::LongStateBranch,
            ::LoopBuildsCollection,
            ::SharedMutableState,
            ::ManualDelegation,
            ::ConstructionOutsideRoot,
        ),
    )
}
