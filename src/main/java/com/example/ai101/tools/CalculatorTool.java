package com.example.ai101.tools;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Map;

/** Exact arithmetic, so the model doesn't have to do it "in its head" (models are unreliable at math). Supports + - * / % ^ and parentheses. */
@Component
public class CalculatorTool implements AgentTool {

    @Override
    public String name() {
        return "calculate";
    }

    @Override
    public String description() {
        return "Evaluates an arithmetic expression and returns the exact result. Supports + - * / % ^ "
                + "(power), unary minus, decimals and parentheses. Use it for any non-trivial arithmetic.";
    }

    @Override
    public Map<String, Object> properties() {
        return Map.of("expression", Map.of(
                "type", "string",
                "description", "The expression, e.g. (12.5 + 3) * 4 ^ 2"));
    }

    @Override
    public String execute(Map<String, Object> input) {
        double result = new Parser(String.valueOf(input.get("expression"))).parse();
        if (Double.isNaN(result) || Double.isInfinite(result)) {
            throw new IllegalArgumentException("Result is not a finite number (division by zero?)");
        }
        // Round to 15 significant digits to hide binary floating-point noise (0.1 + 0.2 -> 0.3).
        return new BigDecimal(result).round(new MathContext(15)).stripTrailingZeros().toPlainString();
    }

    /** Recursive-descent parser: expr = term (('+'|'-') term)*, term = unary (('*'|'/'|'%') unary)*,
     *  unary = ('-'|'+') unary | power, power = primary ('^' unary)?, primary = '(' expr ')' | number */
    private static final class Parser {
        private final String s;
        private int pos;

        Parser(String s) {
            this.s = s;
        }

        double parse() {
            double v = expr();
            skipSpaces();
            if (pos < s.length()) {
                throw new IllegalArgumentException("Unexpected '" + s.charAt(pos) + "' at position " + pos);
            }
            return v;
        }

        private double expr() {
            double v = term();
            while (true) {
                if (eat('+')) v += term();
                else if (eat('-')) v -= term();
                else return v;
            }
        }

        private double term() {
            double v = unary();
            while (true) {
                if (eat('*')) v *= unary();
                else if (eat('/')) v /= unary();
                else if (eat('%')) v %= unary();
                else return v;
            }
        }

        /** Unary minus binds looser than '^', as in math: -2 ^ 2 = -(2 ^ 2) = -4. */
        private double unary() {
            if (eat('-')) return -unary();
            if (eat('+')) return unary();
            return power();
        }

        /** The exponent may carry its own sign (2 ^ -1); right-associative (2 ^ 3 ^ 2 = 2 ^ 9). */
        private double power() {
            double base = primary();
            return eat('^') ? Math.pow(base, unary()) : base;
        }

        private double primary() {
            if (eat('(')) {
                double v = expr();
                if (!eat(')')) throw new IllegalArgumentException("Missing ')' at position " + pos);
                return v;
            }
            return number();
        }

        private double number() {
            skipSpaces();
            int start = pos;
            while (pos < s.length() && (Character.isDigit(s.charAt(pos)) || s.charAt(pos) == '.')) pos++;
            if (start == pos) {
                throw new IllegalArgumentException(pos < s.length()
                        ? "Unexpected '" + s.charAt(pos) + "' at position " + pos
                        : "Unexpected end of expression");
            }
            try {
                return Double.parseDouble(s.substring(start, pos));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Bad number '" + s.substring(start, pos) + "'");
            }
        }

        private boolean eat(char c) {
            skipSpaces();
            if (pos < s.length() && s.charAt(pos) == c) {
                pos++;
                return true;
            }
            return false;
        }

        private void skipSpaces() {
            while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) pos++;
        }
    }
}
