package dev.atui.text;

import dev.atui.action.ActionExecutor;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CompoundConditionTest {

    private final PlaceholderEngine engine = new PlaceholderEngine();

    @Test
    void evaluatesAndOrNotParenthesesContainsAndEmptyStrings() {
        Map<String, String> vars = Map.of(
                "tab", "shop",
                "rank", "VIP_Gold",
                "level", "15",
                "c0", "",
                "c1", "X"
        );

        // Empty string left/right comparisons (fixes empty variable edge case)
        assertTrue(engine.evaluateCondition("%var_c0% == ''", null, vars));
        assertTrue(engine.evaluateCondition("%var_unset% == ''", null, vars));
        assertFalse(engine.evaluateCondition("%var_c1% == ''", null, vars));
        assertTrue(engine.evaluateCondition("%var_c1% != ''", null, vars));

        // AND / OR precedence & parentheses
        assertTrue(engine.evaluateCondition("%var_tab% == shop && %var_level% >= 10", null, vars));
        assertFalse(engine.evaluateCondition("%var_tab% == shop && %var_level% >= 20", null, vars));
        assertTrue(engine.evaluateCondition("%var_tab% == home || (%var_tab% == shop && %var_level% >= 15)", null, vars));
        assertFalse(engine.evaluateCondition("(%var_tab% == home || %var_tab% == quest) && %var_level% >= 10", null, vars));

        // Negation & contains
        assertTrue(engine.evaluateCondition("!(%var_tab% == home)", null, vars));
        assertFalse(engine.evaluateCondition("!(%var_tab% == shop)", null, vars));
        assertTrue(engine.evaluateCondition("%var_rank% contains vip", null, vars));
        assertFalse(engine.evaluateCondition("%var_rank% contains admin", null, vars));
    }

    @Test
    void detectsTicTacToeWinLinesAndSplitsSinglePipeSafely() {
        String xWinExpr =
                "(%shared_var_c0% == X && %shared_var_c1% == X && %shared_var_c2% == X) || "
                        + "(%shared_var_c3% == X && %shared_var_c4% == X && %shared_var_c5% == X) || "
                        + "(%shared_var_c6% == X && %shared_var_c7% == X && %shared_var_c8% == X) || "
                        + "(%shared_var_c0% == X && %shared_var_c4% == X && %shared_var_c8% == X)";

        // Diagonal X win
        Map<String, String> diagWin = Map.of("c0", "X", "c4", "X", "c8", "X", "c1", "O");
        assertTrue(engine.evaluateCondition(xWinExpr, null, diagWin));

        // Incomplete board
        Map<String, String> midGame = Map.of("c0", "X", "c4", "O", "c8", "X");
        assertFalse(engine.evaluateCondition(xWinExpr, null, midGame));

        // splitSinglePipe must keep '||' inside condition intact while splitting single '|'
        List<String> parts = ActionExecutor.splitSinglePipe(
                "%var_a% == 1 || %var_b% == 2 | [message] <green>OK</green> | [message] <red>NO</red>",
                3
        );
        assertEquals(3, parts.size());
        assertEquals("%var_a% == 1 || %var_b% == 2", parts.get(0).trim());
        assertEquals("[message] <green>OK</green>", parts.get(1).trim());
        assertEquals("[message] <red>NO</red>", parts.get(2).trim());
    }
}
