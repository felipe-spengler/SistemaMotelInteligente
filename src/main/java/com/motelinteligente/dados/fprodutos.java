/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.motelinteligente.dados;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JOptionPane;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 *
 * @author MOTEL
 */
public class fprodutos {

    private static final Logger logger = LoggerFactory.getLogger(fprodutos.class);
    private static volatile boolean estruturaEstoqueGarantida = false;

    public static void garantirEstruturaEstoqueNaConexao(Connection conn) throws SQLException {
        try (Statement st = conn.createStatement()) {
            try { st.executeUpdate("ALTER TABLE produtos ADD COLUMN codigo_barras VARCHAR(40) DEFAULT NULL"); } catch (SQLException ignored) {}
            try { st.executeUpdate("ALTER TABLE produtos ADD COLUMN preco_custo DECIMAL(10,2) DEFAULT 0.00"); } catch (SQLException ignored) {}
            try { st.executeUpdate("ALTER TABLE produtos ADD COLUMN estoque_minimo INT DEFAULT 0"); } catch (SQLException ignored) {}
            st.executeUpdate(
                "CREATE TABLE IF NOT EXISTS estoque_movimentacoes (" +
                "  id INT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
                "  data_hora TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP," +
                "  idproduto INT NOT NULL," +
                "  descricao_produto VARCHAR(150) DEFAULT NULL," +
                "  tipo VARCHAR(30) NOT NULL," +
                "  quantidade INT NOT NULL," +
                "  estoque_anterior INT DEFAULT NULL," +
                "  estoque_novo INT DEFAULT NULL," +
                "  custo_unitario DECIMAL(10,2) DEFAULT 0.00," +
                "  fornecedor VARCHAR(120) DEFAULT NULL," +
                "  observacao VARCHAR(255) DEFAULT NULL," +
                "  usuario VARCHAR(100) DEFAULT NULL," +
                "  INDEX idx_est_mov_data (data_hora)," +
                "  INDEX idx_est_mov_prod (idproduto)" +
                ") ENGINE=InnoDB"
            );
        }
    }

    public static void garantirEstruturaEstoque() {
        if (estruturaEstoqueGarantida) return;
        synchronized (fprodutos.class) {
            if (estruturaEstoqueGarantida) return;
            try (Connection link = new fazconexao().conectar()) {
                garantirEstruturaEstoqueNaConexao(link);
                // Garante estrutura também no banco remoto em background (para o site Estoque.php enxergar na hora)
                new Thread(() -> {
                    try (Connection rem = ConexaoRemota.getConnection()) {
                        garantirEstruturaEstoqueNaConexao(rem);
                    } catch (Exception ignored) {}
                }, "EstoqueSchemaRemoto").start();
                estruturaEstoqueGarantida = true;
            } catch (Exception e) {
                logger.warn("[ESTOQUE] Falha ao garantir estrutura de estoque/código de barras: {}", e.getMessage());
            }
        }
    }

    private void registrarMovimentacaoEstoque(Connection link, int idProduto, String desc, String tipo,
            int qtd, Integer estAnt, Integer estNovo, float custoUnit, String fornecedor, String obs) {
        try {
            String usuario = configGlobal.getInstance().getUsuario();
            if (usuario == null || usuario.isEmpty()) usuario = "sistema";
            String sql = "INSERT INTO estoque_movimentacoes (idproduto, descricao_produto, tipo, quantidade, estoque_anterior, estoque_novo, custo_unitario, fornecedor, observacao, usuario) " +
                         "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
            try (PreparedStatement ps = link.prepareStatement(sql)) {
                ps.setInt(1, idProduto);
                ps.setString(2, desc);
                ps.setString(3, tipo);
                ps.setInt(4, qtd);
                if (estAnt != null) ps.setInt(5, estAnt); else ps.setNull(5, java.sql.Types.INTEGER);
                if (estNovo != null) ps.setInt(6, estNovo); else ps.setNull(6, java.sql.Types.INTEGER);
                ps.setFloat(7, custoUnit);
                ps.setString(8, fornecedor);
                ps.setString(9, obs);
                ps.setString(10, usuario);
                ps.executeUpdate();
            }
        } catch (Exception e) {
            logger.debug("[ESTOQUE] Erro ao gravar movimentação: {}", e.getMessage());
        }
    }

    public List<vprodutos> mostrarProduto() {
        garantirEstruturaEstoque();
        List<vprodutos> produtos = new ArrayList<>();
        String consultaSQL = "select * from produtos order by idproduto";

        try (Connection link = new fazconexao().conectar();
                PreparedStatement statement = link.prepareStatement(consultaSQL)) {

            try (ResultSet resultado = statement.executeQuery()) {

                while (resultado.next()) {
                    vprodutos produto = new vprodutos();
                    produto.setIdProduto(resultado.getInt("idproduto"));
                    produto.setDescricao(resultado.getString("descricao"));
                    produto.setValor(resultado.getFloat("valorproduto"));
                    produto.setEstoque(resultado.getString("estoque"));
                    produto.setDataCompra(resultado.getTimestamp("ultimacompra"));
                    try {
                        produto.setCategoria(resultado.getString("categoria"));
                        produto.setImagem(resultado.getString("imagem"));
                        produto.setDetalhes(resultado.getString("detalhes"));
                        produto.setNcm(resultado.getString("ncm"));
                        produto.setCest(resultado.getString("cest"));
                        produto.setCsosn(resultado.getString("csosn"));
                    } catch (SQLException ex) {
                        if (produto.getCategoria() == null) produto.setCategoria("Diversos");
                    }
                    try { produto.setCodigoBarras(resultado.getString("codigo_barras")); } catch (SQLException ignored) {}
                    try { produto.setPrecoCusto(resultado.getFloat("preco_custo")); } catch (SQLException ignored) {}
                    try { produto.setEstoqueMinimo(resultado.getInt("estoque_minimo")); } catch (SQLException ignored) {}
                    produtos.add(produto);
                }
            }

        } catch (SQLException e) {
            logger.error("Erro : mostrarProduto(): ", e);
            JOptionPane.showMessageDialog(null,
                    "Erro ao mostrar produtos: " + e.getMessage(),
                    "Erro", JOptionPane.ERROR_MESSAGE);
        }

        return produtos;
    }

    public boolean diminuiEstoque(int idProduto, int quantidade) {
        garantirEstruturaEstoque();
        String estoqueQuery = "SELECT descricao, estoque FROM produtos WHERE idproduto = ?";
        String updateQuery = "UPDATE produtos SET estoque = ? WHERE idproduto = ?";
        Connection link = null;

        try {
            link = new fazconexao().conectar();
            PreparedStatement statement = link.prepareStatement(estoqueQuery);
            statement.setInt(1, idProduto);
            ResultSet resultado = statement.executeQuery();
            if (resultado.next()) {
                String desc = resultado.getString("descricao");
                String estoque = resultado.getString("estoque");
                try {
                    int estoqueAtual = Integer.parseInt(estoque.trim());
                    int novoEstoque = Math.max(0, estoqueAtual - quantidade);
                    logger.debug("Executando consulta SQL: {}", updateQuery);
                    try (PreparedStatement upd = link.prepareStatement(updateQuery)) {
                        upd.setString(1, String.valueOf(novoEstoque));
                        upd.setInt(2, idProduto);
                        int linhasAfetadas = upd.executeUpdate();
                        if (linhasAfetadas > 0) {
                            logger.info("Estoque atualizado. Produto ID: " + idProduto + " - " + quantidade
                                    + " unidades. Restam: " + novoEstoque);
                            registrarMovimentacaoEstoque(link, idProduto, desc, "SAIDA_VENDA", quantidade,
                                    estoqueAtual, novoEstoque, 0f, null, "Baixa automática por venda");
                        }
                        return linhasAfetadas > 0;
                    }
                } catch (Exception e) {
                    // Produto sem controle numérico de estoque (ex: "-")
                    return false;
                }
            } else {
                return false;
            }
        } catch (SQLException e) {
            logger.error("Erro : diminuiEstoque(): ", e);
            return false;
        } finally {
            try {
                if (link != null && !link.isClosed()) {
                    link.close();
                }
            } catch (SQLException e) {
                logger.error("Erro : diminuiEstoque() finally: ", e);
            }
        }
    }

    public boolean registrarEntradaEstoque(int idProduto, int quantidade, float custoUnitario, String fornecedor, String observacao) {
        garantirEstruturaEstoque();
        if (quantidade <= 0) return false;
        try (Connection link = new fazconexao().conectar()) {
            String desc = "";
            int estoqueAtual = 0;
            try (PreparedStatement ps = link.prepareStatement("SELECT descricao, estoque FROM produtos WHERE idproduto = ?")) {
                ps.setInt(1, idProduto);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) return false;
                    desc = rs.getString("descricao");
                    String estStr = rs.getString("estoque");
                    if (estStr != null && !estStr.trim().isEmpty() && !estStr.trim().equals("-")) {
                        try { estoqueAtual = Integer.parseInt(estStr.trim()); } catch (NumberFormatException ignored) {}
                    }
                }
            }
            int novoEstoque = estoqueAtual + quantidade;
            String sqlUpd = custoUnitario > 0
                    ? "UPDATE produtos SET estoque = ?, ultimacompra = NOW(), preco_custo = ? WHERE idproduto = ?"
                    : "UPDATE produtos SET estoque = ?, ultimacompra = NOW() WHERE idproduto = ?";
            try (PreparedStatement upd = link.prepareStatement(sqlUpd)) {
                upd.setString(1, String.valueOf(novoEstoque));
                if (custoUnitario > 0) {
                    upd.setFloat(2, custoUnitario);
                    upd.setInt(3, idProduto);
                } else {
                    upd.setInt(2, idProduto);
                }
                if (upd.executeUpdate() > 0) {
                    registrarMovimentacaoEstoque(link, idProduto, desc, "ENTRADA_COMPRA", quantidade,
                            estoqueAtual, novoEstoque, custoUnitario, fornecedor, observacao);
                    logger.info("[ESTOQUE] Entrada registrada: produto={} (+{}), estoque {} -> {}, custo={}",
                            idProduto, quantidade, estoqueAtual, novoEstoque, custoUnitario);
                    return true;
                }
            }
        } catch (SQLException e) {
            logger.error("Erro ao registrar entrada de estoque: ", e);
            JOptionPane.showMessageDialog(null, "Erro ao dar entrada no estoque: " + e.getMessage(), "Erro", JOptionPane.ERROR_MESSAGE);
        }
        return false;
    }

    public vprodutos buscarPorCodigoOuBarras(String codigo) {
        garantirEstruturaEstoque();
        if (codigo == null || codigo.trim().isEmpty()) return null;
        String limpo = codigo.trim();
        String sql = "SELECT * FROM produtos WHERE codigo_barras = ? OR CAST(idproduto AS CHAR) = ? LIMIT 1";
        try (Connection link = new fazconexao().conectar(); PreparedStatement st = link.prepareStatement(sql)) {
            st.setString(1, limpo);
            st.setString(2, limpo);
            try (ResultSet rs = st.executeQuery()) {
                if (rs.next()) {
                    vprodutos p = new vprodutos();
                    p.setIdProduto(rs.getInt("idproduto"));
                    p.setDescricao(rs.getString("descricao"));
                    p.setValor(rs.getFloat("valorproduto"));
                    p.setEstoque(rs.getString("estoque"));
                    p.setDataCompra(rs.getTimestamp("ultimacompra"));
                    try { p.setCategoria(rs.getString("categoria")); } catch (SQLException ignored) {}
                    try { p.setCodigoBarras(rs.getString("codigo_barras")); } catch (SQLException ignored) {}
                    try { p.setPrecoCusto(rs.getFloat("preco_custo")); } catch (SQLException ignored) {}
                    try { p.setEstoqueMinimo(rs.getInt("estoque_minimo")); } catch (SQLException ignored) {}
                    return p;
                }
            }
        } catch (SQLException e) {
            logger.error("Erro em buscarPorCodigoOuBarras({}): ", limpo, e);
        }
        return null;
    }

    public boolean verExiste(int numero) {
        String consultaSQL = "SELECT COUNT(*) FROM produtos WHERE idproduto = ?";
        Connection link = null;

        try {
            link = new fazconexao().conectar();
            PreparedStatement statement = link.prepareStatement(consultaSQL);

            statement.setInt(1, numero);
            ResultSet resultado = statement.executeQuery();

            if (resultado.next()) {
                int count = resultado.getInt(1);
                if (count > 0) {
                    link.close();
                    statement.close();
                    return true;

                } else {
                    link.close();
                    statement.close();
                    return false;
                }
            }
        } catch (Exception e) {
            logger.error("Erro : verExiste(): ", e);
            JOptionPane.showConfirmDialog(null, e);
            return false;
        } finally {
            try {
                // Certifique-se de que a conexão seja encerrada mesmo se ocorrerem exceções
                if (link != null && !link.isClosed()) {
                    link.close();
                }
            } catch (SQLException e) {
                JOptionPane.showMessageDialog(null, e);
                logger.error("Erro : verExiste() finally: ", e);

            }
        }

        return false;
    }

    public boolean insercao(vprodutos dados) {
        garantirEstruturaEstoque();
        String sql = "INSERT INTO produtos (idproduto, descricao, valorproduto, estoque, ultimacompra, categoria, imagem, detalhes, ncm, cest, csosn, codigo_barras, preco_custo, estoque_minimo) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        try (Connection link = new fazconexao().conectar();
                PreparedStatement st = link.prepareStatement(sql)) {

            st.setInt(1, dados.getIdProduto());
            st.setString(2, dados.getDescricao());
            st.setFloat(3, dados.getValor());
            st.setString(4, dados.getEstoque());
            st.setTimestamp(5, dados.getDataCompra());
            st.setString(6, dados.getCategoria() != null ? dados.getCategoria() : "Diversos");
            st.setString(7, dados.getImagem());
            st.setString(8, dados.getDetalhes());
            st.setString(9, dados.getNcm());
            st.setString(10, dados.getCest());
            st.setString(11, dados.getCsosn());
            String cb = dados.getCodigoBarras() != null ? dados.getCodigoBarras().trim() : null;
            st.setString(12, (cb != null && !cb.isEmpty()) ? cb : null);
            st.setFloat(13, dados.getPrecoCusto());
            st.setInt(14, dados.getEstoqueMinimo());

            boolean result = st.executeUpdate() > 0;
            if (result)
                logger.info("Novo produto cadastrado: " + dados.getDescricao());
            return result;

        } catch (SQLException e) {
            logger.error("Erro : insercao(): ", e);
            JOptionPane.showMessageDialog(null,
                    "Erro ao inserir produto: " + e.getMessage(),
                    "Erro", JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    public boolean exclusao(int idpassado) {

        String sql = "DELETE FROM produtos WHERE idproduto = ?";

        try (Connection link = new fazconexao().conectar();
                PreparedStatement st = link.prepareStatement(sql)) {

            st.setInt(1, idpassado);
            return st.executeUpdate() > 0;

        } catch (SQLException e) {
            logger.error("Erro : exclusao(): ", e);
            JOptionPane.showMessageDialog(null,
                    "Erro ao excluir produto: " + e.getMessage(),
                    "Erro", JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    public vprodutos getProduto(int idPassado) {

        String sql = "SELECT * FROM produtos WHERE idproduto = ?";
        vprodutos produto = null;

        try (Connection link = new fazconexao().conectar();
                PreparedStatement st = link.prepareStatement(sql)) {

            st.setInt(1, idPassado);

            try (ResultSet rs = st.executeQuery()) {
                if (rs.next()) {
                    produto = new vprodutos();
                    produto.setIdProduto(idPassado);
                    produto.setDescricao(rs.getString("descricao"));
                    produto.setValor(rs.getFloat("valorproduto"));
                    produto.setEstoque(rs.getString("estoque"));
                    try {
                        produto.setCategoria(rs.getString("categoria"));
                        produto.setImagem(rs.getString("imagem"));
                        produto.setDetalhes(rs.getString("detalhes"));
                        produto.setNcm(rs.getString("ncm"));
                        produto.setCest(rs.getString("cest"));
                        produto.setCsosn(rs.getString("csosn"));
                    } catch (SQLException ex) {
                        if (produto.getCategoria() == null) produto.setCategoria("Diversos");
                    }
                    try { produto.setCodigoBarras(rs.getString("codigo_barras")); } catch (SQLException ignored) {}
                    try { produto.setPrecoCusto(rs.getFloat("preco_custo")); } catch (SQLException ignored) {}
                    try { produto.setEstoqueMinimo(rs.getInt("estoque_minimo")); } catch (SQLException ignored) {}
                }
            }

        } catch (SQLException e) {
            logger.error("Erro : getProduto(): ", e);
            JOptionPane.showMessageDialog(null,
                    "Erro ao buscar produto: " + e.getMessage(),
                    "Erro", JOptionPane.ERROR_MESSAGE);
        }

        return produto;
    }

    public boolean exclui(int idpassado) {
        String consultaSQL = "delete from produtos "
                + "where idproduto = " + idpassado;
        Connection link = null;

        try {
            link = new fazconexao().conectar();
            PreparedStatement statement = link.prepareStatement(consultaSQL);
            int n = statement.executeUpdate();
            if (n != 0) {
                link.close();
                statement.close();
                return true;
            } else {
                link.close();
                statement.close();
                return false;
            }
        } catch (Exception e) {
            logger.error("Erro : exclui(): ", e);
            JOptionPane.showConfirmDialog(null, e);
            return false;
        } finally {
            try {
                // Certifique-se de que a conexão seja encerrada mesmo se ocorrerem exceções
                if (link != null && !link.isClosed()) {
                    link.close();
                }
            } catch (SQLException e) {
                logger.error("Erro : exclui() finally: ", e);
                JOptionPane.showMessageDialog(null, e);
            }
        }
    }

    public String getDescicao(String idPassado) {
        String consultaSQL = "SELECT descricao FROM produtos WHERE idproduto = ?";

        try (
                Connection link = new fazconexao().conectar();
                PreparedStatement statement = link.prepareStatement(consultaSQL)) {
            statement.setString(1, idPassado);

            try (ResultSet resultado = statement.executeQuery()) {

                if (resultado.next()) {
                    return resultado.getString("descricao");
                }
            }

        } catch (Exception e) {
            logger.error("Erro : getDescicao(): ", e);
            JOptionPane.showMessageDialog(null, e);
        }

        return null;
    }

    public int getIdProduto(String desc) {
        String sql = "SELECT idproduto FROM produtos WHERE descricao = ?";

        try (Connection link = new fazconexao().conectar(); PreparedStatement st = link.prepareStatement(sql)) {

            st.setString(1, desc);

            try (ResultSet rs = st.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt("idproduto");
                }
            }

        } catch (SQLException e) {
            logger.error("Erro : getIdProduto() : ", e);
            JOptionPane.showMessageDialog(null,
                    "Erro ao buscar o ID do produto: " + e.getMessage(),
                    "Erro", JOptionPane.ERROR_MESSAGE);
        }

        return -1;
    }

    public void removePreVendido(int numeroQuarto, String descricao, int qntd) {

        int idLocacao = new fquartos().getIdLocacao(numeroQuarto);
        int idProduto = getIdProduto(descricao);

        if (idProduto == -1) {
            JOptionPane.showMessageDialog(null, "Erro: Produto não encontrado.",
                    "Erro", JOptionPane.ERROR_MESSAGE);
            return;
        }

        String sql = "DELETE FROM prevendidos "
                + "WHERE idlocacao = ? AND idproduto = ? AND quantidade = ? LIMIT 1";

        try (Connection link = new fazconexao().conectar(); PreparedStatement st = link.prepareStatement(sql)) {

            st.setInt(1, idLocacao);
            st.setInt(2, idProduto);
            st.setInt(3, qntd);
            int removidos = st.executeUpdate();
            if (removidos > 0) {
                float valorItem = getValorProduto(idProduto) * qntd;
                com.motelinteligente.service.AuditoriaService.registrar(
                        "EXCLUSAO_PRODUTO", "ALTA", numeroQuarto, idLocacao, valorItem,
                        "Removido consumo da Suíte " + numeroQuarto + ": " + qntd + "x " + descricao);
            }

        } catch (SQLException e) {
            logger.error("Erro : removePreVendido(): ", e);
            JOptionPane.showMessageDialog(null,
                    "Erro ao deletar prevendidos: " + e.getMessage(),
                    "Erro", JOptionPane.ERROR_MESSAGE);
        }
    }

    public float getValorProduto(int idPassado) {
        String sql = "SELECT valorproduto FROM produtos WHERE idproduto = ?";

        try (Connection link = new fazconexao().conectar(); PreparedStatement st = link.prepareStatement(sql)) {

            st.setInt(1, idPassado);

            try (ResultSet rs = st.executeQuery()) {
                if (rs.next()) {
                    return rs.getFloat("valorproduto");
                }
            }

        } catch (SQLException e) {
            logger.error("Erro : getValorProduto(): ", e);
            JOptionPane.showMessageDialog(null,
                    "Erro ao buscar valor do produto: " + e.getMessage(),
                    "Erro", JOptionPane.ERROR_MESSAGE);
        }

        return 0;
    }

    public void inserirPrevendido(int idLocacao, int idProduto, int quantidade) {
        String usuarioVenda = configGlobal.getInstance().getUsuario();
        if (usuarioVenda != null && usuarioVenda.trim().isEmpty()) {
            usuarioVenda = null;
        }

        String sql = "INSERT INTO prevendidos (idlocacao, idproduto, quantidade, usuario_venda) "
                + "VALUES (?, ?, ?, ?)";

        try (Connection link = new fazconexao().conectar()) {
            configGlobal.garantirColunasComissaoLocal(link);
            try (PreparedStatement st = link.prepareStatement(sql)) {
                st.setInt(1, idLocacao);
                st.setInt(2, idProduto);
                st.setInt(3, quantidade);
                st.setString(4, usuarioVenda);
                st.executeUpdate();
            }
        } catch (SQLException e) {
            logger.error("Erro : inserirPrevendido(): ", e);
            JOptionPane.showMessageDialog(null,
                    "Erro ao inserir prevendido: " + e.getMessage(),
                    "Erro", JOptionPane.ERROR_MESSAGE);
        }
    }

}
