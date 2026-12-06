import java.util.LinkedHashMap;
import java.util.Map;

/** A library record that can settle its own penalty. */
interface PayablePenalty {
    Map<String, Object> settle(String studentId);

    static Map<String, Object> error(String message) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", false);
        result.put("message", message);
        return result;
    }
}