package vn.sosang.calculator;

import java.math.BigInteger;
import java.util.Arrays;

final class Advanced {
    static final String[] TITLES = {
        "Giải tích số", "Phương trình", "Bất phương trình", "Hệ tuyến tính", "Ma trận", "Vectơ",
        "Số phức", "Thống kê", "Xác suất", "Bảng hàm", "Hệ cơ số", "Hằng số vật lý", "Đổi đơn vị",
        "Tỷ lệ", "Tổng và tích", "Đổi tọa độ", "Chia có số dư"
    };
    static final String[] INSTRUCTIONS = {
        "Dòng 1 nhập hàm theo x. Dòng 2 nhập a,b để tính tích phân hoặc chỉ nhập a để tính đạo hàm.",
        "Nhập hệ số từ bậc cao đến bậc thấp, cách nhau bằng dấu phẩy. Hỗ trợ tối đa bậc 4.",
        "Dòng 1 nhập hệ số tối đa bậc 2, cách nhau bằng dấu phẩy. Dòng 2 nhập >, >=, < hoặc <= để so sánh với 0.",
        "Mỗi phương trình một dòng, các hệ số cách nhau bằng dấu phẩy. Vế phải ở cột cuối. Từ 2 đến 4 ẩn.",
        "Dòng 1 nhập det để tính định thức, inv để nghịch đảo hoặc trans để chuyển vị. Với add, sub, mul, tách ma trận A và B bằng một dòng chỉ có chữ B. Mỗi hàng ma trận một dòng, phân cách bằng dấu phẩy.",
        "Dòng 1 nhập dot, cross, angle, add, sub hoặc norm. Mỗi vectơ một dòng, tọa độ cách nhau bằng dấu phẩy.",
        "Dòng 1 nhập +, -, *, /, abs hoặc conj. Mỗi số phức một dòng theo thứ tự phần thực, phần ảo.",
        "Nhập các giá trị x cách nhau bằng dấu phẩy. Thêm dòng y tương ứng để tính hồi quy tuyến tính.",
        "Nhập bin,n,k,p cho nhị thức, pois,k,lambda cho Poisson, hoặc normal,x,mu,sigma cho xác suất tích lũy chuẩn. Dùng binc hoặc poisc cho xác suất tích lũy rời rạc.",
        "Nhập f(x), mỗi dòng một hàm. Nếu cần, thêm g(x) ở dòng kế. Dòng cuối nhập đầu, cuối, bước.",
        "Nhập hệ cơ số và số nguyên, cách nhau bằng dấu phẩy. Hệ cơ số có thể là 2, 8, 10 hoặc 16. Để tính, dùng dạng 16,FF,and,0F với add, sub, mul, div, and, or, xor, xnor hoặc not.",
        "Nhập mã c (tốc độ ánh sáng), h (Planck), e (điện tích), k (Boltzmann), na (Avogadro), g (gia tốc chuẩn) hoặc r (hằng số khí).",
        "Nhập giá trị, đơn vị nguồn, đơn vị đích. Hỗ trợ mm/cm/m/km/in/ft, g/kg/lb, c/f/k, deg/rad và m/s/km/h.",
        "Nhập a,b,?,d hoặc a,b,c,? để giải a:b = c:d.",
        "Nhập sum hoặc prod ở dòng 1, hàm theo x ở dòng 2 và hai cận nguyên a,b ở dòng 3.",
        "Nhập pol,x,y để đổi sang tọa độ cực hoặc rec,r,góc để đổi sang tọa độ vuông góc. Dùng đơn vị góc đang chọn.",
        "Nhập số bị chia và số chia nguyên, cách nhau bằng dấu phẩy."
    };
    static final String[] EXAMPLES = {
        "x^2\n0,3", "1,-5,6", "1,-5,6\n<=", "2,1,5\n1,-1,1", "det\n1,2\n3,4",
        "dot\n1,2,3\n2,1,0", "*\n1,2\n3,-1", "1,2,3,4,5", "bin,5,2,0.5",
        "x^2\n-2,2,1", "16,FF", "c", "100,c,f",
        "3,8,?,12", "sum\nx^2\n1,3", "pol,3,4", "17,5"
    };

    private final int angle;
    private final double ans;

    private Advanced(int angle, double ans) {
        this.angle = angle;
        this.ans = ans;
    }

    static String compute(int mode, String input, int angle, double ans) {
        return new Advanced(angle, ans).run(mode, input.trim().split("\\r?\\n"));
    }

    private String run(int mode, String[] lines) {
        switch (mode) {
            case 0: return calculus(line(lines, 0), numbers(line(lines,1)));
            case 1: return equation(numbers(line(lines,0)));
            case 2: return inequality(numbers(line(lines,0)), line(lines,1).trim());
            case 3: return system(matrix(lines,0));
            case 4: return computeMatrix(lines);
            case 5: return vector(lines);
            case 6: return complex(lines);
            case 7: return statistics(lines);
            case 8: return probability(line(lines,0).split(","));
            case 9: return table(line(lines,0), lines.length > 2 ? line(lines,1) : null,
                numbers(line(lines, lines.length > 2 ? 2 : 1)));
            case 10: return base(line(lines,0).split(","));
            case 11: return constant(line(lines,0).trim());
            case 12: return convert(line(lines,0).split(","));
            case 13: return ratio(line(lines,0).split(",", -1));
            case 14: return indexed(lines);
            case 15: return coordinates(line(lines,0).split(",", -1));
            case 16: return quotient(numbers(line(lines,0)));
            default: throw Calculator.error("Chế độ chưa được hỗ trợ.");
        }
    }

    private String ratio(String[] parts) {
        require(parts.length == 4, "Cần bốn vị trí, trong đó có một dấu hỏi.");
        double a = number(parts[0]), b = number(parts[1]);
        require(b != 0, "Mẫu của tỷ lệ phải khác 0.");
        if (parts[2].trim().equals("?")) {
            double d = number(parts[3]);
            require(d != 0, "Mẫu của tỷ lệ phải khác 0.");
            return "x = " + fmt(a / b * d);
        }
        require(parts[3].trim().equals("?"), "Đặt dấu hỏi ở vị trí thứ 3 hoặc thứ 4.");
        double c = number(parts[2]);
        require(a != 0 && c != 0, "Tỷ lệ này không có một nghiệm xác định hợp lệ.");
        return "x = " + fmt(c / a * b);
    }

    private String indexed(String[] lines) {
        String operation = line(lines,0).trim();
        require(operation.equals("sum") || operation.equals("prod"), "Dùng sum để tính tổng hoặc prod để tính tích.");
        Calculator.Expression expression = Calculator.compile(line(lines,1), angle, ans);
        double[] limits = numbers(line(lines,2));
        require(limits.length == 2 && limits[0] == Math.rint(limits[0]) && limits[1] == Math.rint(limits[1])
            && limits[0] <= limits[1] && limits[1] - limits[0] <= 10000
            && Math.max(Math.abs(limits[0]),Math.abs(limits[1])) <= 1e12, "Cần hai cận nguyên và tối đa 10001 số hạng.");
        boolean sum = operation.equals("sum");
        double result = sum ? 0 : 1;
        for (long i = (long) limits[0]; i <= limits[1]; i++) {
            double value = expression.at(i);
            result = Calculator.finite(sum ? result + value : result * value);
        }
        return fmt(result);
    }

    private String coordinates(String[] parts) {
        require(parts.length == 3, "Cần lệnh và hai tọa độ.");
        String op = parts[0].trim();
        double a = number(parts[1]), b = number(parts[2]);
        double factor = Calculator.factor(angle);
        if (op.equals("pol")) {
            require(a != 0 || b != 0, "Gốc tọa độ không có góc xác định.");
            return "Bán kính = " + fmt(Math.hypot(a,b)) + ", góc = " + fmt(Math.atan2(b,a)/factor);
        }
        require(op.equals("rec") && a >= 0, "Dùng rec với bán kính không âm.");
        return "x = " + fmt(a*Math.cos(b*factor)) + ", y = " + fmt(a*Math.sin(b*factor));
    }

    private static String quotient(double[] parts) {
        require(parts.length == 2 && parts[0] == Math.rint(parts[0]) && parts[1] == Math.rint(parts[1])
            && Math.max(Math.abs(parts[0]),Math.abs(parts[1])) <= 9007199254740991L && parts[1] != 0,
            "Cần hai số nguyên chính xác và số chia khác 0.");
        long a = (long) parts[0], b = (long) parts[1];
        return "Thương = " + (a / b) + ", số dư = " + (a % b);
    }

    private static String line(String[] lines, int index) {
        if (index >= lines.length || lines[index].trim().isEmpty()) throw Calculator.error("Thiếu dữ liệu ở dòng " + (index+1) + ".");
        return lines[index];
    }

    private double number(String text) {
        return Calculator.compile(text.trim(), angle, ans).at(Double.NaN);
    }

    private double[] numbers(String text) {
        String[] parts = text.split(",", -1);
        double[] values = new double[parts.length];
        for (int i = 0; i < parts.length; i++) values[i] = number(parts[i]);
        return values;
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw Calculator.error(message);
    }

    private static String fmt(double value) {
        return Calculator.format(value);
    }

    private static String list(double... values) {
        StringBuilder out = new StringBuilder();
        for (double value : values) {
            if (out.length() > 0) out.append(", ");
            out.append(fmt(value));
        }
        return out.toString();
    }

    private String calculus(String source, double[] limits) {
        require(limits.length == 1 || limits.length == 2, "Nhập một hoặc hai giá trị.");
        Calculator.Expression function = Calculator.compile(source, angle, ans);
        double a = limits[0];
        if (limits.length == 1) {
            double h = 0.0005 * Math.max(1, Math.abs(a));
            return "Xấp xỉ " + fmt((function.at(a - 2*h) - 8*function.at(a-h) + 8*function.at(a+h) - function.at(a+2*h))/(12*h));
        }
        double b = limits[1];
        if (a == b) return "0";
        int steps = 2048;
        double h = (b-a)/steps;
        double total = function.at(a) + function.at(b);
        for (int i = 1; i < steps; i++) total += (i % 2 == 0 ? 2 : 4) * function.at(a + h*i);
        return "Xấp xỉ " + fmt(total*h/3);
    }

    private static double[] reduceDegree(double[] coefficients) {
        int start = 0;
        while (start < coefficients.length - 1 && coefficients[start] == 0) start++;
        return Arrays.copyOfRange(coefficients, start, coefficients.length);
    }

    private static String equation(double[] coefficients) {
        require(coefficients.length <= 5, "Bậc tối đa là 4.");
        double[] a = reduceDegree(coefficients);
        if (a.length == 1) return a[0] == 0 ? "Mọi số đều là nghiệm." : "Vô nghiệm.";
        double[][] roots = roots(a);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < roots.length; i++) {
            if (i > 0) out.append('\n');
            out.append("Nghiệm ").append(i+1).append(" = ").append(complexText(roots[i][0],roots[i][1]));
        }
        return out.toString();
    }

    private static double[][] roots(double[] a) {
        int degree = a.length - 1;
        if (degree == 1) return new double[][]{{-a[1]/a[0],0}};
        if (degree == 2) {
            double scale = Math.max(Math.abs(a[0]),Math.max(Math.abs(a[1]),Math.abs(a[2])));
            double u = a[0]/scale, v = a[1]/scale, w = a[2]/scale;
            double d = v*v-4*u*w;
            if (d < 0) return new double[][]{{-v/(2*u),Math.sqrt(-d)/(2*Math.abs(u))},{-v/(2*u),-Math.sqrt(-d)/(2*Math.abs(u))}};
            if (d == 0) return new double[][]{{-v/(2*u),0},{-v/(2*u),0}};
            double q = -0.5*(v+Math.copySign(Math.sqrt(d),v));
            return new double[][]{{q/u,0},{w/q,0}};
        }
        if (a[degree] == 0) return appendZero(roots(Arrays.copyOf(a,degree)));
        double[] monic = a.clone();
        double radius = 1;
        for (int j = 1; j <= degree; j++) {
            monic[j] = Calculator.finite(a[j]/a[0]);
            radius = Math.max(radius,1+Math.abs(monic[j]));
        }
        double[][] z = new double[degree][2];
        for (int j = 0; j < degree; j++) {
            double phase = 2*Math.PI*j/degree+0.35;
            z[j] = new double[]{radius*Math.cos(phase),radius*Math.sin(phase)};
        }
        for (int iteration = 0; iteration < 250; iteration++) {
            double max = 0;
            for (int j = 0; j < degree; j++) {
                double[] p = {1,0};
                double[] denominator = {1,0};
                for (int k = 1; k <= degree; k++) {
                    p = multiply(p,z[j]);
                    p[0] += monic[k];
                }
                for (int k = 0; k < degree; k++) if (j != k) {
                    denominator = multiply(denominator, new double[]{z[j][0]-z[k][0],z[j][1]-z[k][1]});
                }
                if (denominator[0] == 0 && denominator[1] == 0) { max = Double.POSITIVE_INFINITY; continue; }
                double[] delta = divide(p,denominator);
                z[j][0] -= delta[0];
                z[j][1] -= delta[1];
                max = Math.max(max,Math.hypot(delta[0],delta[1]));
            }
            if (max < 1e-11) {
                for (double[] root : z) if (Math.abs(root[1]) < 1e-10*Math.max(1,Math.abs(root[0]))) root[1] = 0;
                return z;
            }
        }
        throw Calculator.error("Bộ giải chưa hội tụ với các hệ số này.");
    }

    private static double[][] appendZero(double[][] roots) {
        double[][] result = Arrays.copyOf(roots,roots.length+1);
        result[roots.length] = new double[]{0,0};
        return result;
    }

    private static String inequality(double[] coefficients, String operation) {
        require(coefficients.length <= 3, "Bậc tối đa là 2.");
        require(operation.equals("<") || operation.equals(">") || operation.equals("<=") || operation.equals(">="),
            "Cần một dấu so sánh hợp lệ.");
        boolean equal = operation.endsWith("=");
        boolean positive = operation.startsWith(">");
        double[] a = reduceDegree(coefficients);
        boolean outer = (a[0] > 0) == positive;
        if (a.length == 1) return (a[0] == 0 ? equal : outer) ? "Mọi số thực." : "Vô nghiệm.";
        double[][] result = roots(a);
        if (result[0][1] != 0) return outer ? "Mọi số thực." : "Vô nghiệm.";
        if (result.length == 1) {
            String x = fmt(result[0][0]);
            return outer ? (equal ? "[" : "(") + x + ", +∞)" : "(−∞, " + x + (equal ? "]" : ")");
        }
        double low = Math.min(result[0][0], result[1][0]), high = Math.max(result[0][0],result[1][0]);
        if (low == high) {
            if (outer && equal) return "Mọi số thực.";
            if (!outer) return equal ? "{" + fmt(low) + "}" : "Vô nghiệm.";
        }
        if (outer) return "(−∞, " + fmt(low) + (equal ? "]" : ")") + " ∪ "
            + (equal ? "[" : "(") + fmt(high) + ", +∞)";
        return (equal ? "[" : "(") + list(low,high) + (equal ? "]" : ")");
    }

    private double[][] matrix(String[] lines, int first) {
        int height = lines.length - first;
        require(height >= 1 && height <= 4, "Cần từ 1 đến 4 hàng.");
        double[][] matrix = new double[height][];
        for (int i = 0; i < height; i++) {
            matrix[i] = numbers(line(lines,i+first));
            require(matrix[i].length <= 5 && matrix[i].length == matrix[0].length, "Các hàng phải cùng số cột, tối đa 5 cột.");
        }
        return matrix;
    }

    private static int pivot(double[][] m, int first, int col) {
        int row = first;
        for (int i = first+1; i < m.length; i++) if (Math.abs(m[i][col]) > Math.abs(m[row][col])) row = i;
        return row;
    }

    private static void swap(double[][] m, int a, int b) {
        double[] row = m[a];
        m[a] = m[b];
        m[b] = row;
    }

    private static int eliminate(double[][] m, int columns) {
        for (double[] row : m) {
            double scale = 0;
            for (int c = 0; c < columns; c++) scale = Math.max(scale, Math.abs(row[c]));
            if (scale > 0) for (int c = 0; c < row.length; c++) row[c] = Calculator.finite(row[c]/scale);
        }
        int rank = 0;
        for (int col = 0; col < columns && rank < m.length; col++) {
            int pivot = pivot(m,rank,col);
            if (Math.abs(m[pivot][col]) <= 1e-13) continue;
            swap(m, rank, pivot);
            double divisor = m[rank][col];
            for (int j = col; j < m[rank].length; j++) m[rank][j] /= divisor;
            for (int r = 0; r < m.length; r++) {
                if (r == rank) continue;
                double scale = m[r][col];
                for (int j = col; j < m[r].length; j++) m[r][j] -= scale*m[rank][j];
            }
            rank++;
        }
        return rank;
    }

    private static String system(double[][] m) {
        int n = m.length;
        require(n >= 2 && m[0].length == n+1, "Với n ẩn, cần n hàng và n + 1 cột.");
        int rank = eliminate(m,n);
        for (int i = rank; i < n; i++) if (Math.abs(m[i][n]) > 1e-13) return "Hệ vô nghiệm.";
        if (rank != n) return "Hệ có vô số nghiệm.";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < n; i++) {
            if (i > 0) out.append('\n');
            out.append("x").append(i+1).append(" = ").append(fmt(m[i][n]));
        }
        return out.toString();
    }

    private String computeMatrix(String[] lines) {
        String op = line(lines,0).trim();
        if (!op.equals("add") && !op.equals("sub") && !op.equals("mul")) {
            return matrixOperation(op, matrix(lines,1));
        }
        int split = 1;
        while (split < lines.length && !lines[split].trim().equalsIgnoreCase("B")) split++;
        require(split < lines.length, "Cần dòng B để tách hai ma trận.");
        double[][] a = matrix(Arrays.copyOfRange(lines,1,split),0);
        double[][] b = matrix(lines,split+1);
        boolean multiply = op.equals("mul");
        require(a[0].length <= 4 && b[0].length <= 4, "Mỗi ma trận có tối đa 4 cột.");
        require(multiply ? a[0].length == b.length : a.length == b.length && a[0].length == b[0].length,
            "Kích thước hai ma trận không phù hợp với phép tính.");
        double[][] result = new double[a.length][b[0].length];
        for (int i = 0; i < result.length; i++) {
            for (int j = 0; j < result[i].length; j++) {
                if (multiply) {
                    for (int k = 0; k < b.length; k++) result[i][j] += a[i][k]*b[k][j];
                } else result[i][j] = op.equals("add") ? a[i][j]+b[i][j] : a[i][j]-b[i][j];
            }
        }
        return matrixText(result);
    }

    private static String matrixOperation(String op, double[][] m) {
        int n = m.length, columns = m[0].length;
        require(columns <= 4, "Ma trận có tối đa 4 cột.");
        if (op.equals("trans")) {
            double[][] transpose = new double[columns][n];
            for (int i=0;i<n;i++) for(int j=0;j<columns;j++) transpose[j][i] = m[i][j];
            return matrixText(transpose);
        }
        require(n == columns, "Cần ma trận vuông.");
        if (op.equals("inv")) {
            double[][] augmented = new double[n][2*n];
            for (int i = 0; i < n; i++) {
                System.arraycopy(m[i],0,augmented[i],0,n);
                augmented[i][n+i] = 1;
            }
            require(eliminate(augmented,n) == n, "Ma trận không có nghịch đảo.");
            for (int i = 0; i < n; i++) m[i] = Arrays.copyOfRange(augmented[i],n,2*n);
            return matrixText(m);
        }
        require(op.equals("det"), "Dùng det, inv hoặc trans.");
        double determinant = 1;
        for (int c = 0; c < n; c++) {
            int p = pivot(m,c,c);
            if (m[p][c] == 0) return "0";
            if (p != c) determinant = -determinant;
            swap(m,p,c);
            determinant *= m[c][c];
            for (int i = c+1; i < n; i++) {
                double ratio = m[i][c]/m[c][c];
                for (int j = c+1; j < n; j++) m[i][j] -= ratio*m[c][j];
            }
        }
        return fmt(determinant);
    }

    private static String matrixText(double[][] m) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < m.length; i++) {
            if (i > 0) out.append('\n');
            out.append("Hàng ").append(i+1).append(". ").append(list(m[i]));
        }
        return out.toString();
    }

    private String vector(String[] lines) {
        String op = line(lines,0).trim();
        double[] a = numbers(line(lines,1));
        require(a.length == 2 || a.length == 3, "Cần vectơ 2 hoặc 3 chiều.");
        if (op.equals("norm")) return fmt(norm(a));
        double[] b = numbers(line(lines,2));
        require(a.length == b.length, "Cần hai vectơ cùng số chiều.");
        if (op.equals("cross")) {
            require(a.length == 3, "Cần hai vectơ 3 chiều.");
            return list(a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]);
        }
        double dot = 0;
        for (int i = 0; i < a.length; i++) dot += a[i]*b[i];
        if (op.equals("dot")) return fmt(dot);
        if (op.equals("angle")) {
            double length = norm(a)*norm(b);
            require(length > 0, "Vectơ 0 không có hướng.");
            return fmt(Math.acos(Math.max(-1,Math.min(1,dot/length)))/Calculator.factor(angle));
        }
        require(op.equals("add") || op.equals("sub"), "Chọn dot, cross, angle, add, sub hoặc norm.");
        for (int i=0; i<a.length; i++) a[i] += (op.equals("add") ? b[i] : -b[i]);
        return list(a);
    }

    private static double norm(double[] a) {
        double length = 0;
        for (double x : a) length = Math.hypot(length,x);
        return length;
    }

    private String complex(String[] lines) {
        String op = line(lines,0).trim();
        double[] a = numbers(line(lines,1));
        require(a.length == 2, "Nhập phần thực và phần ảo.");
        if (op.equals("abs")) return fmt(norm(a));
        if (op.equals("conj")) return complexText(a[0], -a[1]);
        double[] b = numbers(line(lines,2));
        require(b.length == 2, "Nhập phần thực và phần ảo.");
        switch (op) {
            case "+": return complexText(a[0]+b[0],a[1]+b[1]);
            case "-": return complexText(a[0]-b[0],a[1]-b[1]);
            case "*": a = multiply(a,b); break;
            case "/": a = divide(a,b); break;
            default: throw Calculator.error("Phép tính số phức không hợp lệ.");
        }
        return complexText(a[0],a[1]);
    }

    private static double[] multiply(double[] a, double[] b) {
        return new double[]{a[0]*b[0]-a[1]*b[1],a[0]*b[1]+a[1]*b[0]};
    }

    private static double[] divide(double[] a, double[] b) {
        double d = Math.max(Math.abs(b[0]),Math.abs(b[1]));
        require(d != 0, "Không thể chia cho 0.");
        double r = b[0]/d, i = b[1]/d, norm = r*r+i*i;
        return new double[]{(a[0]/d*r+a[1]/d*i)/norm,(a[1]/d*r-a[0]/d*i)/norm};
    }

    private static String complexText(double real, double imaginary) {
        if (imaginary == 0) return fmt(real);
        if (real == 0) return fmt(imaginary) + " i";
        return fmt(real) + (imaginary < 0 ? " − " : " + ") + fmt(Math.abs(imaginary)) + " i";
    }

    private String statistics(String[] lines) {
        double[] x = numbers(line(lines,0));
        double mx = mean(x);
        if (lines.length == 1) {
            Arrays.sort(x);
            double sigma = Math.sqrt(variation(x,mx,x,mx)/x.length);
            return "Số mẫu = " + x.length + "\nTrung bình = " + fmt(mx)
                + "\nTrung vị = " + fmt(x[(x.length-1)/2]/2 + x[x.length/2]/2)
                + "\nNhỏ nhất = " + fmt(x[0]) + "\nLớn nhất = " + fmt(x[x.length-1])
                + "\nĐộ lệch chuẩn tổng thể = " + fmt(sigma)
                + (x.length > 1 ? "\nĐộ lệch chuẩn mẫu = " + fmt(sigma*Math.sqrt((double)x.length/(x.length-1))) : "");
        }
        double[] y = numbers(line(lines,1));
        require(x.length >= 2 && x.length == y.length, "Cần ít nhất hai cặp x, y.");
        double my = mean(y);
        double vx = variation(x,mx,x,mx), vy = variation(y,my,y,my), cov = variation(x,mx,y,my);
        require(vx > 0, "Các giá trị x phải có biến thiên.");
        double slope = cov/vx;
        return "Mô hình y = a + bx\na = " + fmt(my-slope*mx) + "\nb = " + fmt(slope)
            + (vy > 0 ? "\nr = " + fmt(cov/Math.sqrt(vx)/Math.sqrt(vy)) : "\nr không xác định.");
    }

    private static double mean(double[] values) {
        double total = 0;
        for (double value : values) total += value/values.length;
        return total;
    }

    private static double variation(double[] x, double mx, double[] y, double my) {
        double total = 0;
        for (int i = 0; i < x.length; i++) total += (x[i]-mx)*(y[i]-my);
        return total;
    }

    private static int discrete(double n) {
        require(n >= 0 && n <= 10000 && n == (int)n, "Cần số nguyên từ 0 đến 10000.");
        return (int)n;
    }

    private String probability(String[] parts) {
        String op = parts[0].trim();
        if (op.equals("normal")) {
            require(parts.length == 4, "Dùng normal,x,mu,sigma.");
            double sigma = number(parts[3]);
            require(sigma > 0, "Độ lệch chuẩn phải dương.");
            double z = (number(parts[1])-number(parts[2]))/sigma;
            if (z == 0) return "0.5";
            double t = 1/(1+0.2316419*Math.abs(z));
            double tail = Math.exp(-z*z/2)/Math.sqrt(2*Math.PI)*t*(0.319381530+t*(-0.356563782+t*(1.781477937+t*(-1.821255978+t*1.330274429))));
            return "Xấp xỉ " + fmt(z < 0 ? tail : 1-tail);
        }
        boolean binomial = op.equals("bin") || op.equals("binc");
        require(binomial || op.equals("pois") || op.equals("poisc"), "Chọn bin, binc, pois, poisc hoặc normal.");
        require(parts.length == (binomial ? 4 : 3), "Sai số lượng tham số.");
        int n = binomial ? discrete(number(parts[1])) : 0;
        int k = discrete(number(parts[binomial ? 2 : 1]));
        double p = number(parts[binomial ? 3 : 2]);
        require(p >= 0 && (!binomial || p <= 1), "Tham số xác suất ngoài phạm vi.");
        boolean cumulative = op.endsWith("c");
        int last = binomial ? Math.min(k,n) : k;
        double log = 0, total = 0;
        for (int j=0; j<=last; j++) {
            if (cumulative || j==k) {
                if (p == 0) total += j == 0 ? 1 : 0;
                else if (binomial && p == 1) total += j == n ? 1 : 0;
                else total += Math.exp(log + j*Math.log(p) + (binomial ? (n-j)*Math.log1p(-p) : -p));
            }
            if (j < last) log += binomial ? Math.log(n-j)-Math.log(j+1) : -Math.log(j+1);
        }
        return fmt(Math.min(1,total));
    }

    private String table(String source, String other, double[] range) {
        require(range.length == 3 && range[2] > 0 && range[0] <= range[1], "Cần đầu ≤ cuối và bước dương.");
        double count = Math.floor((range[1]-range[0])/range[2] + 1e-10) + 1;
        require(count <= 100, "Bảng có tối đa 100 hàng.");
        Calculator.Expression function = Calculator.compile(source,angle,ans);
        Calculator.Expression second = other == null ? null : Calculator.compile(other,angle,ans);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < count; i++) {
            if (i > 0) out.append('\n');
            double x = range[0] + i*range[2];
            out.append("x = ").append(fmt(x)).append(". f(x) = ");
            try { out.append(fmt(function.at(x))); }
            catch (IllegalArgumentException e) { out.append("Không xác định"); }
            if (second != null) {
                out.append(". g(x) = ");
                try { out.append(fmt(second.at(x))); }
                catch (IllegalArgumentException e) { out.append("Không xác định"); }
            }
        }
        return out.toString();
    }

    private static String base(String[] parts) {
        require(parts.length >= 2 && parts.length <= 4, "Nhập hệ cơ số, số nguyên và phép tính tùy chọn.");
        String radix = parts[0].trim();
        require(radix.equals("2") || radix.equals("8") || radix.equals("10") || radix.equals("16"), "Chỉ hỗ trợ hệ 2, 8, 10, 16.");
        int base = Integer.parseInt(radix);
        BigInteger value = baseInteger(parts[1],base);
        if (parts.length > 2) {
            String op = parts[2].trim();
            if (op.equals("not")) {
                require(parts.length == 3, "NOT chỉ cần một toán hạng.");
                value = value.not();
            } else {
                require(parts.length == 4, "Phép tính cần thêm một số nguyên.");
                BigInteger right = baseInteger(parts[3],base);
                switch (op) {
                    case "add": value = value.add(right); break;
                    case "sub": value = value.subtract(right); break;
                    case "mul": value = value.multiply(right); break;
                    case "div":
                        require(right.signum() != 0, "Không thể chia cho 0.");
                        value = value.divide(right); break;
                    case "and": value = value.and(right); break;
                    case "or": value = value.or(right); break;
                    case "xor": value = value.xor(right); break;
                    case "xnor": value = value.xor(right).not(); break;
                    default: throw Calculator.error("Phép tính hệ cơ số không hợp lệ.");
                }
            }
        }
        return "Nhị phân = " + value.toString(2) + "\nBát phân = " + value.toString(8)
            + "\nThập phân = " + value + "\nThập lục phân = " + value.toString(16).toUpperCase(java.util.Locale.ROOT);
    }

    private static BigInteger baseInteger(String part, int radix) {
        String input = part.trim();
        require(input.matches("[+-]?[0-9a-fA-F]{1,120}"), "Cần số nguyên có tối đa 120 chữ số.");
        try { return new BigInteger(input,radix); }
        catch (NumberFormatException e) { throw Calculator.error("Có chữ số không thuộc hệ cơ số đã chọn."); }
    }

    private static String constant(String key) {
        switch (key) {
            case "c": return "299792458 m/s";
            case "h": return "6.62607015e-34 J·s";
            case "e": return "1.602176634e-19 C";
            case "k": return "1.380649e-23 J/K";
            case "na": return "6.02214076e23 /mol";
            case "g": return "9.80665 m/s²";
            case "r": return "8.31446261815324 J/(mol·K)";
            default: throw Calculator.error("Mã hằng số không hợp lệ.");
        }
    }

    private String convert(String[] parts) {
        require(parts.length == 3, "Nhập giá trị, đơn vị nguồn, đơn vị đích.");
        String from = parts[1].trim(), to = parts[2].trim();
        double x = number(parts[0]);
        if (Arrays.asList("c","f","k").contains(from) && Arrays.asList("c","f","k").contains(to)) {
            double celsius = from.equals("f") ? (x-32)*5/9 : from.equals("k") ? x-273.15 : x;
            double converted = to.equals("f") ? celsius*9/5+32 : to.equals("k") ? celsius+273.15 : celsius;
            return fmt(converted) + (to.equals("k") ? " K" : " °" + to.toUpperCase(java.util.Locale.ROOT));
        }
        String[][] units = {{"mm","cm","m","km","in","ft"},{"g","kg","lb"},{"deg","rad"},{"m/s","km/h"}};
        double[][] factors = {{0.001,0.01,1,1000,0.0254,0.3048},{0.001,1,0.45359237},{Math.PI/180,1},{1,1/3.6}};
        for (int i=0; i<units.length; i++) {
            int a = Arrays.asList(units[i]).indexOf(from), b = Arrays.asList(units[i]).indexOf(to);
            if (a >= 0 && b >= 0) return fmt(x*factors[i][a]/factors[i][b]) + " " + to;
        }
        throw Calculator.error("Hai đơn vị phải cùng loại và được hỗ trợ.");
    }
}
