package db.migration;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class V7MoveJudgeCasesTest {

    @Test
    void casesBecomeTheStandardInputTheProgramUsedToRead() throws Exception {
        String json = """
                {"inputDefinitions":[{"name":"nums","type":"INTEGER_ARRAY"},{"name":"s","type":"STRING"},
                {"name":"big","type":"LONG"},{"name":"grid","type":"INTEGER_MATRIX"}],
                "outputDefinition":{"type":"BOOLEAN"},
                "cases":[{"inputs":[[2,7],"a b\\"c","10000000000",[[1,2],[3,4]]],"expectedOutput":true}]}
                """;

        V7__move_judge_cases.Converted converted = V7__move_judge_cases.convert(json);

        assertEquals("{\"inputDefinitions\":[{\"name\":\"nums\",\"type\":\"INTEGER_ARRAY\"},{\"name\":\"s\",\"type\":\"STRING\"},"
                + "{\"name\":\"big\",\"type\":\"LONG\"},{\"name\":\"grid\",\"type\":\"INTEGER_MATRIX\"}],"
                + "\"outputDefinition\":{\"type\":\"BOOLEAN\"}}", converted.definitions());
        assertEquals(1, converted.cases().size());
        assertArrayEquals(new String[]{"[2,7]\n\"a b\\\"c\"\n10000000000\n[[1,2],[3,4]]", "true"},
                converted.cases().getFirst());
    }

    @Test
    void emptyOrMissingJsonIsSkipped() throws Exception {
        assertNull(V7__move_judge_cases.convert(null));
        assertNull(V7__move_judge_cases.convert(" "));
        assertEquals(0, V7__move_judge_cases.convert("{\"inputDefinitions\":[]}").cases().size());
    }
}
