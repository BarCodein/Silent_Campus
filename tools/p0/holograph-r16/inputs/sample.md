# 简谐运动

质点沿水平直线振动

$$
x(t) = A\cos(\omega t + \varphi)
$$

$$
A = 0.08\,\mathrm{m}
$$

经过平衡位置时速率最大

$$
v_{\mathrm{max}} = A\omega
$$

加速度方向与位移方向相反

$$
a = -\omega^{2} x
$$

周期由质量和劲度系数决定

$$
T = 2\pi\sqrt{\frac{m}{k}}
$$

## 计算与检验

先化简分式再考虑自变量的范围

$$
\frac{1}{1 + \frac{1}{x}} = \frac{x}{x + 1}
$$

速度对时间的积分等于位移的变化量

$$
\int_{0}^{T} v(t)\,\mathrm{d}t = \Delta x
$$

不同质量可以写成对角矩阵

$$
\begin{pmatrix} m & 0 \\ 0 & M \end{pmatrix}
$$

最后检查分段函数在零点处的取值

$$
s(t) = \begin{cases} A\cos(\omega t), & t \ge 0 \\ 0, & t < 0 \end{cases}
$$
